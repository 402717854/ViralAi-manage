-- ----------------------------
-- 渠道资金管理（应对「财务对账 → 客户资金 → 渠道账户」页签）
--
-- 表：
--   1. crm_supplier_fund_account  渠道资金账户（预付款余额，1 渠道 × 1 币种 1 行）
--   2. crm_supplier_fund_flow     渠道资金流水（只增不改，错误用反向流水冲正）
--   3. crm_supplier_recharge      渠道付款单（对应客户侧充值单）
--   4. crm_supplier_refund        渠道退回单（对应客户侧退款单）
--   5. crm_supplier_fund_adjust   渠道资金人工调账单
--
-- 设计要点：
--   1. 与客户资金（crm_customer_account 体系）表结构对称，但**独立成表**，
--      不改动任何存量客户资金表与账单结算链路，对存量零风险；
--   2. 命名用 fund 中缀消歧：crm_supplier_account 已表示「渠道 API 密钥账户」，
--      与本脚本的资金账户毫无关系；
--   3. 账户币种恒等于 crm_supplier.currency（渠道计费币种是唯一事实来源），
--      因此正常情况一个渠道只有 1 行账户；唯一键仍按 (supplier_id, currency) 建，
--      为未来多币种渠道留余地，避免届时改主键；
--   4. 流水金额恒为正数，方向由 biz_type 唯一决定（见 SupplierFundBizTypeEnum），
--      direction 表示「对账户余额的影响」而非真实资金流向：
--      渠道退回（渠道把钱退回平台）是出账，与客户退款同方向，全系统语义统一。
--
-- 幂等：全部语句可重复执行；MySQL 5.7+ / 8.0。
-- ----------------------------

-- ----------------------------
-- 1、渠道资金账户
-- ----------------------------
create table if not exists `crm_supplier_fund_account` (
  `id`             bigint(20)     not null auto_increment                    comment '主键',
  `supplier_id`    bigint(20)     not null                                   comment '渠道ID crm_supplier.id',
  `currency`       varchar(8)     not null default 'CNY'                     comment '账户币种，恒等于 crm_supplier.currency',
  `balance`        decimal(20,8)  not null default 0.00000000                comment '账面余额（平台在该渠道的预付款）',
  `frozen_amount`  decimal(20,8)  not null default 0.00000000                comment '冻结金额（当前未启用）',
  `total_recharge` decimal(20,8)  not null default 0.00000000                comment '累计付款',
  `total_deduct`   decimal(20,8)  not null default 0.00000000                comment '累计成本扣减',
  `total_refund`   decimal(20,8)  not null default 0.00000000                comment '累计退回',
  `version`        int(11)        not null default 0                         comment '乐观锁版本号',
  `status`         tinyint(4)     not null default 1                         comment '1正常 0冻结',
  `last_flow_time` datetime       default null                               comment '最近一次资金变动时间',
  `create_time`    datetime       not null default current_timestamp         comment '创建时间',
  `update_time`    datetime       default null on update current_timestamp   comment '更新时间',
  primary key (`id`),
  unique key `uk_supplier_currency` (`supplier_id`, `currency`)
) engine=innodb auto_increment=1 comment='渠道资金账户（预付款余额）';

-- ----------------------------
-- 2、渠道资金流水（只增不改）
-- ----------------------------
create table if not exists `crm_supplier_fund_flow` (
  `id`             bigint(20)     not null auto_increment                    comment '主键',
  `flow_no`        varchar(64)    not null                                   comment '流水号 SFL-{yyyyMMdd}-{6位序列}',
  `account_id`     bigint(20)     not null                                   comment '账户ID crm_supplier_fund_account.id',
  `supplier_id`    bigint(20)     not null                                   comment '渠道ID（冗余，便于按渠道检索）',
  `currency`       varchar(8)     not null default 'CNY'                     comment '币种（冗余，避免跨币种聚合误算）',
  `biz_type`       tinyint(4)     not null                                   comment '1付款 2成本扣减 3退回 4人工调增 5人工调减 6冲销退回 7期初余额 8成本扣减撤销 9撤销冲销',
  `biz_id`         bigint(20)     not null                                   comment '业务单据ID（付款单/退回单/调账单/结算单）',
  `biz_no`         varchar(64)    default null                               comment '业务单据编号，冗余便于展示',
  `direction`      tinyint(4)     not null                                   comment '1入账（余额增） 2出账（余额减）',
  `amount`         decimal(20,8)  not null                                   comment '变动金额（恒为正数）',
  `balance_before` decimal(20,8)  not null                                   comment '变动前余额',
  `balance_after`  decimal(20,8)  not null                                   comment '变动后余额',
  `settle_id`      bigint(20)     default null                               comment '关联成本结算单ID（P1 预留）',
  `settle_no`      varchar(64)    default null                               comment '关联成本结算单号（P1 预留）',
  `bill_cycle`     varchar(32)    default null                               comment '关联账期 yyyy-MM（成本扣减时必填）',
  `remark`         varchar(500)   default null                               comment '备注',
  `operator`       bigint(20)     not null                                   comment '操作人',
  `create_time`    datetime       not null default current_timestamp         comment '创建时间',
  primary key (`id`),
  unique key `uk_flow_no` (`flow_no`),
  unique key `uk_biz` (`biz_type`, `biz_id`),
  key `idx_supplier_time` (`supplier_id`, `create_time`),
  key `idx_settle_id` (`settle_id`)
) engine=innodb auto_increment=1 comment='渠道资金流水';

-- ----------------------------
-- 3、渠道付款单（平台向渠道付款）
-- ----------------------------
create table if not exists `crm_supplier_recharge` (
  `id`               bigint(20)     not null auto_increment                  comment '主键',
  `recharge_no`      varchar(64)    not null                                 comment '付款单号 SRC-{yyyyMMdd}-{6位序列}',
  `supplier_id`      bigint(20)     not null                                 comment '渠道ID',
  `currency`         varchar(8)     not null default 'CNY'                   comment '币种（快照，等于渠道币种）',
  `amount`           decimal(20,8)  not null                                 comment '付款金额',
  `pay_type`         tinyint(4)     not null default 1                       comment '1对公转账 2平台余额划转 3其他',
  `pay_account`      varchar(200)   default null                             comment '我方付款账户（户名）',
  `receiver_name`    varchar(200)   default null                             comment '渠道收款户名',
  `receiver_account` varchar(64)    default null                             comment '渠道收款账号（建议只存后四位）',
  `pay_time`         datetime       default null                             comment '付款时间',
  `bank_serial_no`   varchar(128)   default null                             comment '银行流水号',
  `voucher_url`      varchar(500)   default null                             comment '凭证附件地址',
  `status`           tinyint(4)     not null default 0                       comment '0待审核 1已入账 2已驳回',
  `auditor`          bigint(20)     default null                             comment '审核人',
  `audit_time`       datetime       default null                             comment '审核时间',
  `audit_remark`     varchar(500)   default null                             comment '审核意见',
  `remark`           varchar(500)   default null                             comment '备注',
  `creator`          bigint(20)     not null                                 comment '登记人',
  `create_time`      datetime       not null default current_timestamp       comment '创建时间',
  `update_time`      datetime       default null on update current_timestamp comment '更新时间',
  primary key (`id`),
  unique key `uk_recharge_no` (`recharge_no`),
  unique key `uk_supplier_serial` (`supplier_id`, `bank_serial_no`),
  key `idx_supplier_status` (`supplier_id`, `status`),
  key `idx_status_create` (`status`, `create_time`)
) engine=innodb auto_increment=1 comment='渠道付款单';

-- ----------------------------
-- 4、渠道退回单（渠道把预付款退回平台）
-- ----------------------------
create table if not exists `crm_supplier_refund` (
  `id`               bigint(20)     not null auto_increment                  comment '主键',
  `refund_no`        varchar(64)    not null                                 comment '退回单号 SRF-{yyyyMMdd}-{6位序列}',
  `supplier_id`      bigint(20)     not null                                 comment '渠道ID',
  `currency`         varchar(8)     not null default 'CNY'                   comment '币种（快照）',
  `amount`           decimal(20,8)  not null                                 comment '退回金额',
  `refund_type`      tinyint(4)     not null default 1                       comment '1原路退回 2其他方式',
  `receive_name`     varchar(200)   default null                             comment '我方收款户名',
  `receive_account`  varchar(64)    default null                             comment '我方收款账号',
  `receive_bank`     varchar(200)   default null                             comment '我方开户行',
  `voucher_no`       varchar(128)   default null                             comment '到账凭证号',
  `reason`           varchar(500)   not null                                 comment '退回原因',
  `status`           tinyint(4)     not null default 0                       comment '0待审批 1已退回 2已驳回',
  `auditor`          bigint(20)     default null                             comment '审批人',
  `audit_time`       datetime       default null                             comment '审批时间',
  `audit_remark`     varchar(500)   default null                             comment '审批意见',
  `creator`          bigint(20)     not null                                 comment '申请人',
  `create_time`      datetime       not null default current_timestamp       comment '创建时间',
  `update_time`      datetime       default null on update current_timestamp comment '更新时间',
  primary key (`id`),
  unique key `uk_refund_no` (`refund_no`),
  key `idx_supplier_status` (`supplier_id`, `status`)
) engine=innodb auto_increment=1 comment='渠道退回单';

-- ----------------------------
-- 5、渠道资金人工调账单
--   调账无业务来源单据，而流水唯一键 (biz_type, biz_id) 需要一个稳定唯一值，
--   因此单独建表生成调账单号，避免拿易变数值硬凑 biz_id 导致无法追溯。
-- ----------------------------
create table if not exists `crm_supplier_fund_adjust` (
  `id`           bigint(20)     not null auto_increment                      comment '主键',
  `adjust_no`    varchar(64)    not null                                     comment '调账单号 SAD-{yyyyMMdd}-{6位序列}',
  `supplier_id`  bigint(20)     not null                                     comment '渠道ID',
  `currency`     varchar(8)     not null default 'CNY'                       comment '币种',
  `direction`    tinyint(4)     not null                                     comment '1调增 2调减',
  `amount`       decimal(20,8)  not null                                     comment '调账金额',
  `reason`       varchar(500)   not null                                     comment '调账原因',
  `voucher_url`  varchar(500)   default null                                 comment '凭证附件地址',
  `creator`      bigint(20)     not null                                     comment '操作人',
  `create_time`  datetime       not null default current_timestamp           comment '创建时间',
  primary key (`id`),
  unique key `uk_adjust_no` (`adjust_no`),
  key `idx_supplier_time` (`supplier_id`, `create_time`)
) engine=innodb auto_increment=1 comment='渠道资金人工调账单';

-- ----------------------------
-- 6、字符集与排序规则对齐（必读：不对齐则列表查询必报错）
--
-- 本脚本的建表语句没有显式声明 COLLATE，表会继承数据库实例的默认排序规则。
-- 一旦实例默认与存量 crm_supplier 表不一致，就会出现典型故障：
--   docker-compose 用 --collation-server=utf8mb4_general_ci 起库 → 新表 general_ci
--   而存量 CRM 表来自历史库                               → unicode_ci
-- 此时 CrmSupplierFundAccountMapper.selectAccountList 的
--   left join crm_supplier_fund_account a
--          on a.supplier_id = s.id and a.currency = s.currency
-- 会抛：
--   Illegal mix of collations (utf8mb4_general_ci,IMPLICIT)
--     and (utf8mb4_unicode_ci,IMPLICIT) for operation '='
--
-- 这里不猜、不写死：直接读 crm_supplier.currency 列的实际字符集/排序规则作为基准，
-- 把 5 张资金表对齐过去。重复执行安全（已一致的表不会被重建）。
-- ----------------------------
set @fund_target_charset = (
    select CHARACTER_SET_NAME from information_schema.COLUMNS
     where TABLE_SCHEMA = database() and TABLE_NAME = 'crm_supplier' and COLUMN_NAME = 'currency' limit 1
);
set @fund_target_collation = (
    select COLLATION_NAME from information_schema.COLUMNS
     where TABLE_SCHEMA = database() and TABLE_NAME = 'crm_supplier' and COLUMN_NAME = 'currency' limit 1
);

-- 逐表对齐：仅当当前排序规则与基准不同才执行 ALTER，避免无谓重建
set @s = (select if(t.TABLE_COLLATION = @fund_target_collation, 'select 1',
              concat('alter table `crm_supplier_fund_account` convert to character set ',
                     @fund_target_charset, ' collate ', @fund_target_collation))
            from information_schema.TABLES t
           where t.TABLE_SCHEMA = database() and t.TABLE_NAME = 'crm_supplier_fund_account');
set @s = ifnull(@s, 'select 1');
prepare stmt_collate from @s; execute stmt_collate; deallocate prepare stmt_collate;

set @s = (select if(t.TABLE_COLLATION = @fund_target_collation, 'select 1',
              concat('alter table `crm_supplier_fund_flow` convert to character set ',
                     @fund_target_charset, ' collate ', @fund_target_collation))
            from information_schema.TABLES t
           where t.TABLE_SCHEMA = database() and t.TABLE_NAME = 'crm_supplier_fund_flow');
set @s = ifnull(@s, 'select 1');
prepare stmt_collate from @s; execute stmt_collate; deallocate prepare stmt_collate;

set @s = (select if(t.TABLE_COLLATION = @fund_target_collation, 'select 1',
              concat('alter table `crm_supplier_recharge` convert to character set ',
                     @fund_target_charset, ' collate ', @fund_target_collation))
            from information_schema.TABLES t
           where t.TABLE_SCHEMA = database() and t.TABLE_NAME = 'crm_supplier_recharge');
set @s = ifnull(@s, 'select 1');
prepare stmt_collate from @s; execute stmt_collate; deallocate prepare stmt_collate;

set @s = (select if(t.TABLE_COLLATION = @fund_target_collation, 'select 1',
              concat('alter table `crm_supplier_refund` convert to character set ',
                     @fund_target_charset, ' collate ', @fund_target_collation))
            from information_schema.TABLES t
           where t.TABLE_SCHEMA = database() and t.TABLE_NAME = 'crm_supplier_refund');
set @s = ifnull(@s, 'select 1');
prepare stmt_collate from @s; execute stmt_collate; deallocate prepare stmt_collate;

set @s = (select if(t.TABLE_COLLATION = @fund_target_collation, 'select 1',
              concat('alter table `crm_supplier_fund_adjust` convert to character set ',
                     @fund_target_charset, ' collate ', @fund_target_collation))
            from information_schema.TABLES t
           where t.TABLE_SCHEMA = database() and t.TABLE_NAME = 'crm_supplier_fund_adjust');
set @s = ifnull(@s, 'select 1');
prepare stmt_collate from @s; execute stmt_collate; deallocate prepare stmt_collate;

-- 校验：5 张表应与 crm_supplier.currency 的排序规则完全一致
select t.TABLE_NAME, t.TABLE_COLLATION, @fund_target_collation as target_collation,
       if(t.TABLE_COLLATION = @fund_target_collation, 'OK', 'MISMATCH') as result
  from information_schema.TABLES t
 where t.TABLE_SCHEMA = database()
   and t.TABLE_NAME in ('crm_supplier_fund_account', 'crm_supplier_fund_flow',
                        'crm_supplier_recharge', 'crm_supplier_refund', 'crm_supplier_fund_adjust');

-- ----------------------------
-- 7、菜单与按钮权限
--    结构：财务对账 → 资金管理 → 渠道账户管理（C）
--    「资金管理」目录由 crm_customer_fund.sql 创建，此处只建它下面的渠道子菜单，
--    避免两份脚本各自建同名目录导致重复节点。
--    渠道账户管理内含「渠道账户 / 付款单 / 退回单」三个页签。
-- ----------------------------
set @fund_dir = (select menu_id from sys_menu
                  where menu_name = '资金管理' and menu_type = 'M' order by menu_id limit 1);
-- 兜底：资金管理目录尚未创建时退挂财务对账目录，避免渠道入口整枝丢失
set @fund_dir = ifnull(@fund_dir, (select menu_id from sys_menu
                                    where path = 'finance' and menu_type = 'M' order by menu_id limit 1));
set @fund_dir = ifnull(@fund_dir, 0);

-- 7.1 渠道账户管理（C）：沿用 crm:fund:supplier:list 权限码，已有角色授权无需重配
--     route_name 必须显式指定：后端 getRouteName() 未配置时取 path 首字母大写，
--     path 'channel' 会得到路由名 'Channel'，与其他 menu 的 path 撞名时
--     Vue Router 会删除同名旧路由，导致另一个页面静默 404。此处固定为 'FundChannel'。
insert into sys_menu (menu_id, menu_name, parent_id, order_num, path, component, query, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time,
                      update_by, update_time, remark)
select (select ifnull(max(menu_id), 0) + 1 from sys_menu), '渠道账户管理', @fund_dir, 2, 'channel',
       'crm/fund/channel/index', '', 'FundChannel',
       1, 0, 'C', '0', '0', 'crm:fund:supplier:list', 'money', 'admin', sysdate(), '', null,
       '渠道账户、付款单、退回单'
from dual where @fund_dir > 0
  and not exists (select 1 from sys_menu where perms = 'crm:fund:supplier:list');

-- 7.2 旧版升级 / 已有菜单校正：
--     早期脚本把 crm:fund:supplier:list 建成挂在客户资金下的 F 按钮，这里原地升级为 C 菜单，
--     保留 menu_id 从而不破坏 sys_role_menu 已有授权；
--     已是 C 菜单的库同样走这一段，用于补上 route_name（未指定时会与「客户管理」路由重名）。
update sys_menu
   set menu_name  = '渠道账户管理',
       menu_type  = 'C',
       path       = 'channel',
       component  = 'crm/fund/channel/index',
       route_name = 'FundChannel',
       parent_id  = @fund_dir,
       order_num  = 2,
       visible    = '0',
       icon       = 'money',
       remark     = '渠道账户、付款单、退回单'
 where perms = 'crm:fund:supplier:list'
   and menu_type in ('F', 'C')
   and @fund_dir > 0;

set @fund_menu = (select menu_id from sys_menu where perms = 'crm:fund:supplier:list' limit 1);

-- 7.3 按钮权限（挂在「渠道账户管理」下）

insert into sys_menu (menu_id, menu_name, parent_id, order_num, path, component, query, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time,
                      update_by, update_time, remark)
select (select ifnull(max(menu_id), 0) + 1 from sys_menu), '渠道付款登记', @fund_menu, 11, '', '', '', '',
       1, 0, 'F', '0', '0', 'crm:fund:supplier:recharge', '#', 'admin', sysdate(), '', null, '登记向渠道付款的单据'
from dual where @fund_menu is not null
  and not exists (select 1 from sys_menu where perms = 'crm:fund:supplier:recharge');

insert into sys_menu (menu_id, menu_name, parent_id, order_num, path, component, query, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time,
                      update_by, update_time, remark)
select (select ifnull(max(menu_id), 0) + 1 from sys_menu), '渠道付款审核', @fund_menu, 12, '', '', '', '',
       1, 0, 'F', '0', '0', 'crm:fund:supplier:recharge-audit', '#', 'admin', sysdate(), '', null, '审核渠道付款单并入账'
from dual where @fund_menu is not null
  and not exists (select 1 from sys_menu where perms = 'crm:fund:supplier:recharge-audit');

insert into sys_menu (menu_id, menu_name, parent_id, order_num, path, component, query, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time,
                      update_by, update_time, remark)
select (select ifnull(max(menu_id), 0) + 1 from sys_menu), '渠道退回申请', @fund_menu, 13, '', '', '', '',
       1, 0, 'F', '0', '0', 'crm:fund:supplier:refund', '#', 'admin', sysdate(), '', null, '发起渠道预付款退回'
from dual where @fund_menu is not null
  and not exists (select 1 from sys_menu where perms = 'crm:fund:supplier:refund');

insert into sys_menu (menu_id, menu_name, parent_id, order_num, path, component, query, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time,
                      update_by, update_time, remark)
select (select ifnull(max(menu_id), 0) + 1 from sys_menu), '渠道退回审批', @fund_menu, 14, '', '', '', '',
       1, 0, 'F', '0', '0', 'crm:fund:supplier:refund-audit', '#', 'admin', sysdate(), '', null, '审批渠道退回并扣减余额'
from dual where @fund_menu is not null
  and not exists (select 1 from sys_menu where perms = 'crm:fund:supplier:refund-audit');

insert into sys_menu (menu_id, menu_name, parent_id, order_num, path, component, query, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time,
                      update_by, update_time, remark)
select (select ifnull(max(menu_id), 0) + 1 from sys_menu), '渠道人工调账', @fund_menu, 15, '', '', '', '',
       1, 0, 'F', '0', '0', 'crm:fund:supplier:adjust', '#', 'admin', sysdate(), '', null, '渠道预付款调增/调减与期初导入'
from dual where @fund_menu is not null
  and not exists (select 1 from sys_menu where perms = 'crm:fund:supplier:adjust');

insert into sys_menu (menu_id, menu_name, parent_id, order_num, path, component, query, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time,
                      update_by, update_time, remark)
select (select ifnull(max(menu_id), 0) + 1 from sys_menu), '渠道资金导出', @fund_menu, 16, '', '', '', '',
       1, 0, 'F', '0', '0', 'crm:fund:supplier:export', '#', 'admin', sysdate(), '', null, '导出渠道账户与流水'
from dual where @fund_menu is not null
  and not exists (select 1 from sys_menu where perms = 'crm:fund:supplier:export');

-- ----------------------------
-- 7.4 角色授权
--   已授予「客户账户管理」查看权限的角色，同步授予渠道侧查看权限；
--   付款/审核/退回/调账属于资金动作，不自动下发，由管理员按岗位单独授予。
--   目录「资金管理」必须一并授权，否则 RuoYi 渲染侧边栏时会因父节点无权限而整枝隐藏。
-- ----------------------------
insert ignore into sys_role_menu (role_id, menu_id)
select distinct rm.role_id, m.menu_id
from sys_role_menu rm
join sys_menu src on src.menu_id = rm.menu_id and src.perms = 'crm:fund:list'
join sys_menu m on (m.perms = 'crm:fund:supplier:list' or m.menu_id = @fund_dir);

-- ----------------------------
-- 8、回滚（人工执行，默认注释）
-- ----------------------------
-- drop table if exists crm_supplier_fund_flow;
-- drop table if exists crm_supplier_fund_account;
-- drop table if exists crm_supplier_recharge;
-- drop table if exists crm_supplier_refund;
-- drop table if exists crm_supplier_fund_adjust;
-- delete from sys_role_menu where menu_id in (select menu_id from sys_menu where perms like 'crm:fund:supplier:%');
-- delete from sys_menu where perms like 'crm:fund:supplier:%';
