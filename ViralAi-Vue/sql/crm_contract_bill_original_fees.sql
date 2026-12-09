-- ============================================================
-- 对账账单：新增「原始消耗金额」total_original_fees
-- 依赖：crm_contract_bill（父账单）、crm_contract_bill_sub（子账单）、crm_contract_usage（用量台账）
-- 数据库：MySQL 5.7+ / 8.0
-- 幂等：可重复执行
--
-- 口径说明：
--   1. 该字段汇总 crm_contract_usage.total_fees，即网关上报的「折扣前原始消耗」。
--      它不是应收、也不是成本，而是二者的共同基数：
--        应收 = total_fees × 售价折扣、成本 = total_fees × 成本折扣（见 CrmUsageMatchEngine）。
--      因此任意账单都可用 total_sell_amount ÷ total_original_fees 反算加权售价折扣，
--      这是对账时核对「折扣有没有被正确执行」的唯一锚点。
--   2. 命名刻意用 fees 而非 amount：本项目 total_fees（原始消耗）与 *_amount（乘过折扣的金额）
--      是两个不同口径，统一成 amount 会抹掉区分（详见 docs/原始消耗金额-开发方案.md §1.3）。
--   3. 父账单按 bill_id 归集、子账单按 bill_id + 自然日归集，与 selectDailyGroupsByBillId
--      的既有口径完全一致；不能用 call_time 区间回填，否则会把账单生成后新增的用量算进来。
--   4. 业务价值：为「原始消耗 → 应收/成本」提供可核对的中转量。不改变任何既有金额字段，
--      结算链路（updateBillSettle）不读取本字段。
--
-- 部署说明：与 crm_contract_bill_sub.sql 一致，不加入 deploy/mysql/init 的 FILES 列表
--   （依赖 crm_contract_bill 已存在），由发布流程单独按顺序执行：
--     1) 本脚本   2) crm_contract_bill_sub.sql（其第 3 段历史重建 SQL 已同步补字段）
-- ============================================================

-- ----------------------------
-- 1、加列（沿用项目既有的 crm_add_column_if_missing 约定，签名与 crm_customer_fund.sql 一致）
-- ----------------------------
drop procedure if exists crm_add_column_if_missing;
delimiter $$
create procedure crm_add_column_if_missing(in p_table varchar(64), in p_column varchar(64), in p_ddl varchar(500))
begin
  -- 同时判断表是否存在：全新库若先执行本脚本、后建表，ALTER 会因表不存在而中断；
  -- 此时直接跳过，由建表脚本（crm_finance_reconcile.sql / crm_contract_bill_sub.sql）自带该列
  if exists (select 1 from information_schema.tables
              where table_schema = database() and table_name = p_table)
     and not exists (select 1 from information_schema.columns
                      where table_schema = database() and table_name = p_table and column_name = p_column) then
    set @crm_ddl = concat('alter table `', p_table, '` add column ', p_ddl);
    prepare crm_stmt from @crm_ddl;
    execute crm_stmt;
    deallocate prepare crm_stmt;
  end if;
end$$
delimiter ;

call crm_add_column_if_missing('crm_contract_bill', 'total_original_fees',
  '`total_original_fees` decimal(20,8) not null default 0.00000000 comment ''原始消耗金额 = Σ usage.total_fees（折扣前，应收与成本的共同基数）'' after `total_tokens`');

call crm_add_column_if_missing('crm_contract_bill_sub', 'total_original_fees',
  '`total_original_fees` decimal(20,8) not null default 0.00000000 comment ''当日原始消耗金额 = Σ 当日 usage.total_fees（折扣前）'' after `total_tokens`');

drop procedure if exists crm_add_column_if_missing;

-- ----------------------------
-- 2、历史回填
--    where ... = 0 表示「尚未回填」：已回填的非零账单不会重复计算；
--    真实原始消耗即为 0 的账单（存量流水未上报 total_fees）会被重复扫描，但结果恒为 0，无副作用。
-- ----------------------------

-- 2.1 父账单：按 bill_id 归集的用量汇总（与子账单口径同源）
update crm_contract_bill b
   set b.total_original_fees = (
       select ifnull(sum(u.total_fees), 0) from crm_contract_usage u where u.bill_id = b.id
   )
 where b.total_original_fees = 0;

-- 2.2 子账单：按 bill_id + 自然日归集
update crm_contract_bill_sub s
   set s.total_original_fees = (
       select ifnull(sum(u.total_fees), 0) from crm_contract_usage u
        where u.bill_id = s.bill_id and date(u.call_time) = s.bill_date
   )
 where s.total_original_fees = 0;

-- ----------------------------
-- 3、校验（应在部署后立即执行）
-- ----------------------------

-- 3.1 父子一致性：子账单之和必须等于父账单，返回 >0 说明有账单需要重跑第 2 段
select count(1) as parent_child_mismatch_count
  from crm_contract_bill b
 where b.total_original_fees <> (
       select ifnull(sum(s.total_original_fees), 0) from crm_contract_bill_sub s where s.bill_id = b.id
 );

-- 3.2 单账核对：父账单应等于其名下用量之和，返回 >0 说明回填未覆盖（或回填期间台账被并发修改）
select count(1) as usage_mismatch_count
  from crm_contract_bill b
 where b.total_original_fees <> (
       select ifnull(sum(u.total_fees), 0) from crm_contract_usage u where u.bill_id = b.id
 );

-- 3.3 折扣可反算抽样：原始消耗非 0 的账单，应收/原始消耗应落在合同售价折扣附近。
--     偏差过大（如 >1）通常意味着该账单用量存在反推误差或跨折扣批量混算，需人工核对。
--     注意：本查询仅为核对参考，不参与任何业务判定。
-- select b.bill_no, b.bill_cycle, b.currency,
--        b.total_original_fees, b.total_sell_amount, b.total_cost_amount,
--        round(b.total_sell_amount / nullif(b.total_original_fees, 0), 6) as sell_ratio,
--        round(b.total_cost_amount / nullif(b.total_original_fees, 0), 6) as cost_ratio
--   from crm_contract_bill b
--  where b.total_original_fees <> 0
--  order by b.id desc
--  limit 50;

-- ----------------------------
-- 4、回滚（谨慎，确认无业务依赖后执行）
-- ----------------------------
-- alter table crm_contract_bill     drop column total_original_fees;
-- alter table crm_contract_bill_sub drop column total_original_fees;
