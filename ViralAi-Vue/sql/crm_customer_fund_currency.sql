-- ============================================================
-- 客户账户多币种（人民币 CNY / 美元 USD）
-- 依赖：crm_customer_fund.sql、crm_contract.sql、crm_finance_reconcile.sql、
--       crm_contract_bill_sub.sql、crm_supplier 表已存在
-- 数据库：MySQL 5.7+ / 8.0
-- 幂等：可重复执行
--
-- 设计口径（详见 docs/客户账户多币种-需求文档.md v1.3）：
--   1. 币种只决定「扣哪个账户、归哪类统计」，系统内不做任何汇率折算，
--      不存汇率、不提供跨币种合计金额。
--   2. 渠道 crm_supplier.currency 是币种的第一事实来源；合同币种必须等于渠道币种；
--      账单生成时把币种快照下来，结算只扣「账单币种」对应的账户。
--   3. 存量渠道全部为人民币渠道（业务已确认），脚本统一回填 CNY，无需人工甄别；
--      美元渠道只会在新渠道建档时出现，不会污染历史账单。
--   4. 账户唯一键由 customer_id 改为 (customer_id, currency)，一个客户最多两个账户。
--
-- 部署说明：本脚本不随全新库初始化执行（依赖既有表与存量数据），由发布流程单独执行。
-- ============================================================


-- ----------------------------
-- 0、备份（可选但强烈建议）
--    本次只改唯一键、不动余额数值；如需回滚唯一键结构，有备份更稳。
-- ----------------------------
-- create table crm_customer_account_bak_20261120 as select * from crm_customer_account;
-- create table crm_customer_account_flow_bak_20261120 as select * from crm_customer_account_flow;


-- ----------------------------
-- 1、加列：MySQL 5.7 不支持 add column if not exists，用存储过程判重
-- ----------------------------
drop procedure if exists crm_add_column_if_missing;
delimiter $$
create procedure crm_add_column_if_missing(in p_table varchar(64), in p_column varchar(64), in p_ddl varchar(500))
begin
  if not exists (select 1 from information_schema.columns
                  where table_schema = database() and table_name = p_table and column_name = p_column) then
    set @crm_ddl = concat('alter table `', p_table, '` add column ', p_ddl);
    prepare crm_stmt from @crm_ddl;
    execute crm_stmt;
    deallocate prepare crm_stmt;
  end if;
end$$
delimiter ;

-- 1.1 客户资金账户：账户币种
call crm_add_column_if_missing('crm_customer_account', 'currency',
  '`currency` varchar(8) not null default ''CNY'' comment ''账户币种 CNY/USD'' after `customer_id`');

-- 1.2 资金流水：币种冗余，便于按币种筛选与对账
call crm_add_column_if_missing('crm_customer_account_flow', 'currency',
  '`currency` varchar(8) not null default ''CNY'' comment ''币种（与所属账户一致）'' after `customer_id`');

-- 1.3 充值单：充值币种
call crm_add_column_if_missing('crm_customer_recharge', 'currency',
  '`currency` varchar(8) not null default ''CNY'' comment ''充值币种 CNY/USD'' after `customer_id`');

-- 1.4 退款单：退款币种
call crm_add_column_if_missing('crm_customer_refund', 'currency',
  '`currency` varchar(8) not null default ''CNY'' comment ''退款币种 CNY/USD'' after `customer_id`');

-- 1.5 人工调账单：调账目标账户币种
call crm_add_column_if_missing('crm_customer_fund_adjust', 'currency',
  '`currency` varchar(8) not null default ''CNY'' comment ''调账币种 CNY/USD'' after `customer_id`');

-- 1.6 渠道：计费币种（合同币种的约束来源）
--     after `name`：supplier_type 为后续增量列，老环境可能尚未添加，不以其为锚点
call crm_add_column_if_missing('crm_supplier', 'currency',
  '`currency` varchar(8) not null default ''CNY'' comment ''渠道计费币种 CNY/USD'' after `name`');

-- 1.7 合同：计费币种（后端强校验必须等于所配置渠道的 currency）
call crm_add_column_if_missing('crm_contract', 'currency',
  '`currency` varchar(8) not null default ''CNY'' comment ''计费币种 CNY/USD'' after `supplier_id`');

-- 1.8 合同明细：冗余继承父合同币种（用量匹配引擎只查明细，避免回表合同）
call crm_add_column_if_missing('crm_contract_product', 'currency',
  '`currency` varchar(8) not null default ''CNY'' comment ''币种（继承合同，前端不可编辑）'' after `supplier_id`');

-- 1.9 用量台账：应收币种（来自合同，账单与看板按此归集）
call crm_add_column_if_missing('crm_contract_usage', 'currency',
  '`currency` varchar(8) not null default ''CNY'' comment ''应收币种（来自合同）'' after `product_code`');

-- 1.10 父账单：币种快照（结算只认账单快照，不回查合同）
call crm_add_column_if_missing('crm_contract_bill', 'currency',
  '`currency` varchar(8) not null default ''CNY'' comment ''账单币种（合同快照）'' after `bill_cycle`');

-- 1.11 子账单：与父账单保持一致（生成时强校验，不一致则事务回滚）
call crm_add_column_if_missing('crm_contract_bill_sub', 'currency',
  '`currency` varchar(8) not null default ''CNY'' comment ''账单币种（父账单快照）'' after `bill_cycle`');

drop procedure if exists crm_add_column_if_missing;


-- ----------------------------
-- 2、账户唯一键：customer_id -> (customer_id, currency)
--    一个客户可同时持有人民币与美元账户，两账户余额/流水/累计完全独立。
-- ----------------------------
set @has_old_uk = (
  select count(*) from information_schema.statistics
   where table_schema = database() and table_name = 'crm_customer_account'
     and index_name = 'uk_customer_id' and non_unique = 0
);
set @ddl = if(@has_old_uk > 0,
  'alter table crm_customer_account drop index uk_customer_id',
  'select ''index uk_customer_id already dropped'' as msg');
prepare stmt from @ddl;
execute stmt;
deallocate prepare stmt;

set @has_new_uk = (
  select count(*) from information_schema.statistics
   where table_schema = database() and table_name = 'crm_customer_account'
     and index_name = 'uk_customer_currency' and non_unique = 0
);
set @ddl = if(@has_new_uk = 0,
  'alter table crm_customer_account add unique key uk_customer_currency (customer_id, currency)',
  'select ''index uk_customer_currency already exists'' as msg');
prepare stmt from @ddl;
execute stmt;
deallocate prepare stmt;


-- ----------------------------
-- 3、存量数据回填：全部按人民币
--    存量渠道/合同/账单/用量/账户/流水/单据在改造前均只有人民币一种口径，
--    因此这里的回填是确定性的，不存在需要业务甄别的行。
-- ----------------------------
update crm_supplier               set currency = 'CNY' where currency is null or currency = '';
update crm_contract               set currency = 'CNY' where currency is null or currency = '';
update crm_contract_product       set currency = 'CNY' where currency is null or currency = '';
update crm_contract_usage         set currency = 'CNY' where currency is null or currency = '';
update crm_contract_bill          set currency = 'CNY' where currency is null or currency = '';
update crm_contract_bill_sub      set currency = 'CNY' where currency is null or currency = '';
update crm_customer_account       set currency = 'CNY' where currency is null or currency = '';
update crm_customer_account_flow  set currency = 'CNY' where currency is null or currency = '';
update crm_customer_recharge      set currency = 'CNY' where currency is null or currency = '';
update crm_customer_refund        set currency = 'CNY' where currency is null or currency = '';
update crm_customer_fund_adjust   set currency = 'CNY' where currency is null or currency = '';

-- 明细币种严格继承父合同（历史脏数据在此一次性对齐，避免校验 3.4 报错）
update crm_contract_product p
  join crm_contract c on c.id = p.contract_id
   set p.currency = c.currency
 where p.currency <> c.currency;

-- 用量币种继承合同；无合同归属的用量保持 CNY
update crm_contract_usage u
  join crm_contract c on c.id = u.contract_id
   set u.currency = c.currency
 where u.currency <> c.currency;

-- 账单与子账单币种对齐合同（避免历史补充账单口径不一致）
update crm_contract_bill b
  join crm_contract c on c.id = b.contract_id
   set b.currency = c.currency
 where b.currency <> c.currency;

update crm_contract_bill_sub s
  join crm_contract_bill b on b.id = s.bill_id
   set s.currency = b.currency
 where s.currency <> b.currency;

-- 流水币种对齐所属账户（流水按 account_id 归属，比按客户归属更准确）
update crm_customer_account_flow f
  join crm_customer_account a on a.id = f.account_id
   set f.currency = a.currency
 where f.currency <> a.currency;


-- ----------------------------
-- 4、索引：按币种筛选的列表与统计
-- ----------------------------
set @has_index = (
  select count(*) from information_schema.statistics
   where table_schema = database() and table_name = 'crm_contract_bill'
     and index_name = 'idx_bill_currency_cycle'
);
set @ddl = if(@has_index = 0,
  'alter table crm_contract_bill add key idx_bill_currency_cycle (currency, bill_cycle)',
  'select ''index idx_bill_currency_cycle already exists'' as msg');
prepare stmt from @ddl;
execute stmt;
deallocate prepare stmt;

set @has_index = (
  select count(*) from information_schema.statistics
   where table_schema = database() and table_name = 'crm_supplier'
     and index_name = 'idx_supplier_currency'
);
set @ddl = if(@has_index = 0,
  'alter table crm_supplier add key idx_supplier_currency (currency)',
  'select ''index idx_supplier_currency already exists'' as msg');
prepare stmt from @ddl;
execute stmt;
deallocate prepare stmt;


-- ----------------------------
-- 5、字典：币种
--    前端下拉、标签颜色统一走字典，避免各页面硬编码文案。
-- ----------------------------
insert into sys_dict_type (dict_name, dict_type, status, create_by, create_time, remark)
select '币种', 'crm_currency', '0', 'admin', sysdate(), 'CRM 计费/账户币种'
from dual where not exists (select 1 from sys_dict_type where dict_type = 'crm_currency');

insert into sys_dict_data (dict_sort, dict_label, dict_value, dict_type, css_class, list_class, is_default, status, create_by, create_time, remark)
select 1, '人民币', 'CNY', 'crm_currency', '', 'primary', 'Y', '0', 'admin', sysdate(), '人民币账户/人民币计费'
from dual where not exists (select 1 from sys_dict_data where dict_type = 'crm_currency' and dict_value = 'CNY');

insert into sys_dict_data (dict_sort, dict_label, dict_value, dict_type, css_class, list_class, is_default, status, create_by, create_time, remark)
select 2, '美元', 'USD', 'crm_currency', '', 'success', 'N', '0', 'admin', sysdate(), '美元账户/美元计费'
from dual where not exists (select 1 from sys_dict_data where dict_type = 'crm_currency' and dict_value = 'USD');


-- ----------------------------
-- 6、迁移校验（6 条，全部必须返回 0 行 / 0 条）
-- ----------------------------
-- 6.1 账户币种取值合法
select count(*) as err_account_currency from crm_customer_account
 where currency not in ('CNY', 'USD');

-- 6.2 流水币种与所属账户一致
select count(*) as err_flow_currency from crm_customer_account_flow f
  join crm_customer_account a on a.id = f.account_id
 where f.currency <> a.currency;

-- 6.3 账单币种与合同币种一致
select count(*) as err_bill_currency from crm_contract_bill b
  join crm_contract c on c.id = b.contract_id
 where b.currency <> c.currency;

-- 6.4 合同明细币种与合同一致
select count(*) as err_product_currency from crm_contract_product p
  join crm_contract c on c.id = p.contract_id
 where p.currency <> c.currency;

-- 6.5 合同币种与所配置渠道币种一致
--     存量渠道全为 CNY，此处预期 0 条；若不为 0，说明渠道币种被误改为 USD，改回后重跑
select c.id as contract_id, c.contact_no, c.currency as contract_currency,
       c.supplier_id, s.currency as supplier_currency
  from crm_contract c
  join crm_supplier s on s.id = c.supplier_id
 where c.deleted = 0
   and c.currency <> s.currency;

-- 6.6 账实校验：逐账户核对 余额 = Σ入账 − Σ出账
--     必须按 account_id 逐账户比对，按 customer_id 汇总会掩盖单账户错账
select a.id as account_id, a.customer_id, a.currency, a.balance,
       ifnull(sum(case when f.direction = 1 then f.amount else -f.amount end), 0) as flow_sum
  from crm_customer_account a
  left join crm_customer_account_flow f on f.account_id = a.id
 group by a.id, a.customer_id, a.currency, a.balance
having abs(a.balance - flow_sum) > 0.00000001;


-- ============================================================
-- 7、回滚（按需执行；默认注释）
-- ============================================================
-- -- 7.1 唯一键回退
-- alter table crm_customer_account drop index uk_customer_currency;
-- alter table crm_customer_account add unique key uk_customer_id (customer_id);
--
-- -- 7.2 索引回退
-- alter table crm_contract_bill drop index idx_bill_currency_cycle;
-- alter table crm_supplier drop index idx_supplier_currency;
--
-- -- 7.3 删列回退（先确认无 USD 数据，否则会连同美元账户余额一起丢失）
-- -- select currency, count(*) from crm_customer_account group by currency;
-- alter table crm_customer_account      drop column currency;
-- alter table crm_customer_account_flow drop column currency;
-- alter table crm_customer_recharge     drop column currency;
-- alter table crm_customer_refund       drop column currency;
-- alter table crm_customer_fund_adjust  drop column currency;
-- alter table crm_supplier              drop column currency;
-- alter table crm_contract              drop column currency;
-- alter table crm_contract_product      drop column currency;
-- alter table crm_contract_usage        drop column currency;
-- alter table crm_contract_bill         drop column currency;
-- alter table crm_contract_bill_sub     drop column currency;
--
-- -- 7.4 字典回退
-- delete from sys_dict_data where dict_type = 'crm_currency';
-- delete from sys_dict_type where dict_type = 'crm_currency';
