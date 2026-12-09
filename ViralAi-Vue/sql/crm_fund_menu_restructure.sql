-- ----------------------------
-- 资金菜单结构调整（已上线环境迁移脚本）
--
-- 改造前：财务对账 → 客户资金（C，单页 4 个页签）
-- 改造后：财务对账 → 资金管理（M 目录）
--                     ├── 客户账户管理（C）→ 客户账户 / 充值单 / 退款单
--                     └── 渠道账户管理（C）→ 渠道账户 / 付款单 / 退回单
--
-- 设计要点：
--   1. 旧「客户资金」菜单 **原地升级** 为「资金管理」目录，保留 menu_id，
--      因此 sys_role_menu 里已存在的角色授权不会失效；
--   2. 权限码分配：客户账户管理沿用 crm:fund:list（角色无需重配），
--      渠道账户管理沿用 crm:fund:supplier:list；
--   3. 目录「资金管理」必须与子菜单一并授权，否则 RuoYi 渲染侧边栏时
--      会因父节点无权限而把整枝隐藏；
--   4. 前端组件路径同步变更：crm/fund/index → crm/fund/customer/index，
--      旧文件已删除，不跑本脚本会白屏。
--   5. 两个新菜单必须显式指定 route_name（FundCustomer / FundChannel）：
--      「客户账户管理」path=customer 与既有「客户管理」path=customer 重名，
--      后端未配 route_name 时会各自算出路由名 Customer，Vue Router 同名覆盖，
--      导致「客户管理」/crm/customer 静默 404。详见 §3.3 与 §6.2。
--
-- 幂等：可重复执行。MySQL 5.7+ / 8.0。
-- 前置：crm_customer_fund.sql、crm_supplier_fund.sql 已执行过（存量表与按钮权限已存在）。
-- ----------------------------

-- ----------------------------
-- 0、定位父级目录
-- ----------------------------
set @crm_parent = (select menu_id from sys_menu
                    where menu_type = 'M' and parent_id = 0
                      and (path = 'crm' or menu_name like '%CRM%')
                    order by (path = 'crm') desc, menu_id
                    limit 1);
set @crm_parent = ifnull(@crm_parent, 0);

set @finance_dir = (select menu_id from sys_menu
                     where path = 'finance' and menu_type = 'M' and parent_id = @crm_parent limit 1);
set @finance_dir = ifnull(@finance_dir, @crm_parent);

-- ----------------------------
-- 1、资金管理目录：优先原地升级旧「客户资金」C 菜单
-- ----------------------------
set @fund_dir = (select menu_id from sys_menu
                  where menu_name = '资金管理' and menu_type = 'M' limit 1);

-- 1.1 旧「客户资金」C → 「资金管理」M（保留 menu_id 与 path 'fund'）
--     清空 perms，把 crm:fund:list 让给下一级「客户账户管理」
update sys_menu
   set menu_name = '资金管理',
       menu_type = 'M',
       component = '',
       perms     = '',
       icon      = 'wallet',
       order_num = 5,
       remark    = '资金管理目录：客户账户与渠道账户'
 where menu_type = 'C'
   and perms = 'crm:fund:list'
   and @fund_dir is null
 order by menu_id
 limit 1;

set @fund_dir = (select menu_id from sys_menu
                  where menu_name = '资金管理' and menu_type = 'M' limit 1);

-- 1.2 全新环境：直接建目录
insert into sys_menu (menu_id, menu_name, parent_id, order_num, path, component, query, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time,
                      update_by, update_time, remark)
select (select ifnull(max(menu_id), 0) + 1 from sys_menu), '资金管理', @finance_dir, 5, 'fund', '', '', '',
       1, 0, 'M', '0', '0', '', 'wallet', 'admin', sysdate(), '', null, '资金管理目录：客户账户与渠道账户'
from dual where @fund_dir is null;

set @fund_dir = (select menu_id from sys_menu
                  where menu_name = '资金管理' and menu_type = 'M' limit 1);

-- ----------------------------
-- 2、客户账户管理（C）
-- ----------------------------
insert into sys_menu (menu_id, menu_name, parent_id, order_num, path, component, query, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time,
                      update_by, update_time, remark)
select (select ifnull(max(menu_id), 0) + 1 from sys_menu), '客户账户管理', @fund_dir, 1, 'customer',
       'crm/fund/customer/index', '', 'FundCustomer',
       1, 0, 'C', '0', '0', 'crm:fund:list', 'money', 'admin', sysdate(), '', null, '客户账户、充值单、退款单'
from dual where @fund_dir is not null
  and not exists (select 1 from sys_menu where perms = 'crm:fund:list');

set @customer_menu = (select menu_id from sys_menu where perms = 'crm:fund:list' limit 1);

-- 已有菜单的库：校正 component、父级与 route_name（防止历史上指向旧路径 crm/fund/index）
update sys_menu
   set parent_id  = @fund_dir,
       path       = 'customer',
       component  = 'crm/fund/customer/index',
       route_name = 'FundCustomer',
       order_num  = 1,
       menu_name  = '客户账户管理',
       remark     = '客户账户、充值单、退款单'
 where menu_id = @customer_menu
   and @fund_dir is not null;

-- ----------------------------
-- 3、渠道账户管理（C）
-- ----------------------------
insert into sys_menu (menu_id, menu_name, parent_id, order_num, path, component, query, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time,
                      update_by, update_time, remark)
select (select ifnull(max(menu_id), 0) + 1 from sys_menu), '渠道账户管理', @fund_dir, 2, 'channel',
       'crm/fund/channel/index', '', 'FundChannel',
       1, 0, 'C', '0', '0', 'crm:fund:supplier:list', 'money', 'admin', sysdate(), '', null,
       '渠道账户、付款单、退回单'
from dual where @fund_dir is not null
  and not exists (select 1 from sys_menu where perms = 'crm:fund:supplier:list');

-- 3.1 早期脚本把 crm:fund:supplier:list 建成挂在客户菜单下的 F 按钮，原地升级为 C 菜单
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
   and menu_type = 'F'
   and @fund_dir is not null;

set @channel_menu = (select menu_id from sys_menu where perms = 'crm:fund:supplier:list' limit 1);

-- 已有菜单的库：校正父级与 route_name
update sys_menu
   set parent_id  = @fund_dir,
       route_name = 'FundChannel',
       order_num  = 2
 where menu_id = @channel_menu
   and @fund_dir is not null;

-- ----------------------------
-- 3.3 路由名称去重（幂等，本段是本次故障的修复点）
--
--     后端 getRouteName() 在 route_name 为空时直接用 path 首字母大写作为路由名：
--       「客户管理」      path=customer → 路由名 Customer
--       「客户账户管理」  path=customer → 路由名 Customer   ← 与上一行重名
--     Vue Router 4 添加同名路由时会先删除已存在的同名路由，
--     且前端 filterChildren() 会把三级菜单扁平化成 /crm 的兄弟路由，
--     于是后注册的「客户账户管理」把「客户管理」的 /crm/customer 顶掉了，
--     表现为「客户管理」点进去 404，而资金页面正常。
--
--     修复：给资金侧两个菜单显式指定 route_name，path 保持不变（URL 不变）。
--     同时覆盖已有库——不依赖上面的 insert 是否真的插入过。
-- ----------------------------
update sys_menu
   set route_name = 'FundCustomer'
 where perms = 'crm:fund:list'
   and menu_type = 'C'
   and (route_name is null or route_name = '');

update sys_menu
   set route_name = 'FundChannel'
 where perms = 'crm:fund:supplier:list'
   and menu_type = 'C'
   and (route_name is null or route_name = '');

-- ----------------------------
-- 4、按钮权限迁移到新父节点
--    客户侧：crm:fund:xxx（排除 supplier）
--    渠道侧：crm:fund:supplier:xxx
-- ----------------------------
update sys_menu
   set parent_id = @customer_menu
 where menu_type = 'F'
   and perms like 'crm:fund:%'
   and perms not like 'crm:fund:supplier:%'
   and @customer_menu is not null
   and (parent_id is null or parent_id <> @customer_menu);

update sys_menu
   set parent_id = @channel_menu
 where menu_type = 'F'
   and perms like 'crm:fund:supplier:%'
   and @channel_menu is not null
   and (parent_id is null or parent_id <> @channel_menu);

-- ----------------------------
-- 5、角色授权补齐
--    旧菜单原地升级后，角色持有的原 menu_id 变成了「资金管理」目录权限，
--    但缺少两个子菜单，必须补授，否则侧边栏只显示空目录。
-- ----------------------------
insert ignore into sys_role_menu (role_id, menu_id)
select distinct rm.role_id, @customer_menu
from sys_role_menu rm
where rm.menu_id = @fund_dir and @customer_menu is not null;

insert ignore into sys_role_menu (role_id, menu_id)
select distinct rm.role_id, @fund_dir
from sys_role_menu rm
where rm.menu_id in (@customer_menu, @channel_menu) and @fund_dir is not null;

-- ----------------------------
-- 6、校验
-- ----------------------------
-- 6.1 资金菜单树
select m.menu_id, m.parent_id, m.menu_name, m.menu_type, m.path, m.component, m.route_name, m.perms,
       m.order_num, ifnull(p.menu_name, '-') as parent_name
  from sys_menu m
  left join sys_menu p on p.menu_id = m.parent_id
 where m.menu_id = @fund_dir
    or m.parent_id = @fund_dir
    or (m.menu_type = 'F' and m.perms like 'crm:fund:%')
 order by m.parent_id, m.order_num, m.menu_id;

-- 6.2 全库路由名重复检查（必须返回空集）
--     后端 getRouteName() = route_name 非空则取值，否则取 path 首字母大写。
--     两条 C/M 菜单算出同一个名字时，Vue Router 会让其中一个页面静默 404。
--     注意：path 含 '/' 的（如 customer/index）按整串首字母大写，此处用同样规则计算。
--     用子查询别名 rn 分组，避免 alias 与 route_name 列同名时 MySQL 优先取列、分组失效。
select t.rn as route_name, count(1) as cnt,
       group_concat(concat(t.menu_id, ':', t.menu_name, '(', t.path, ')') order by t.menu_id) as menus
  from (select menu_id, menu_name, path,
               concat(upper(substr(ifnull(nullif(route_name, ''), path), 1, 1)),
                      substr(ifnull(nullif(route_name, ''), path), 2)) as rn
          from sys_menu
         where menu_type in ('C', 'M')
           and status = '0') t
 group by t.rn
having count(1) > 1
 order by cnt desc, t.rn;

-- ----------------------------
-- 7、回滚（人工执行，默认注释）
--    回滚需要把两个子菜单的 menu_id 重新指回，风险较高，建议回滚用数据库备份恢复。
-- ----------------------------
-- delete from sys_role_menu where menu_id in (@customer_menu, @channel_menu);
-- delete from sys_menu where menu_id in (@customer_menu, @channel_menu);
-- update sys_menu set menu_name = '客户资金', menu_type = 'C', component = 'crm/fund/index',
--                     perms = 'crm:fund:list', icon = 'wallet'
--  where menu_id = @fund_dir;
