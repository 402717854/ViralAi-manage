-- ----------------------------
-- 网关原始流水：上传去重所需索引
--
-- 背景：
--   上传模板已取消「流水号」「模型编码」「模型变体」三列，流水号由后端按行内容生成
--   （UP-yyyyMMddHHmmss-摘要）。为避免同一笔流水换文件重导时，因时间毫秒、费用小数位等
--   格式差异导致流水号不同而被重复计费，上传接口会按
--   「客户 + 渠道 + 账户 + 调用时间区间」一次载入已有流水，在内存按业务键比对。
--
-- 为什么需要新索引：
--   该查询条件是 supplier_account_id = ? and call_time between ? and ?，
--   现有 idx_account_product_time(supplier_account_id, product_code, call_time) 的第二列
--   product_code 不是等值条件，call_time 无法用于范围裁剪；补 (supplier_account_id, call_time)
--   可让区间直接走索引，避免单账户几十万条流水全量扫描。
--
-- 本脚本可重复执行。
-- ----------------------------
set @has_index = (
  select count(*) from information_schema.statistics
   where table_schema = database()
     and table_name = 'gateway_call_log'
     and index_name = 'idx_account_call_time'
);
set @ddl = if(@has_index = 0,
  'alter table gateway_call_log add key idx_account_call_time (supplier_account_id, call_time)',
  'select ''index idx_account_call_time already exists'' as msg');
prepare stmt from @ddl;
execute stmt;
deallocate prepare stmt;

-- 回滚（如需）：
-- alter table gateway_call_log drop key idx_account_call_time;
