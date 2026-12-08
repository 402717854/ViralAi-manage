-- ----------------------------
-- AWS Bedrock 账单飞书通知
-- 执行：每日 10:00、19:00 拉取「当月 1 日 ~ 今天」的 Cost Explorer 成本，
--       合计为当月消耗，正文列表展示最近 7 天，聚合后推送到飞书群
-- 调度目标：awsBedrockBillTask.noticeLastSevenDays()
--   也可带参改口径（近 N 天）并指定账户（多个账户用逗号隔开，留空表示全部账户）：
--   awsBedrockBillTask.noticeLastSevenDays(7L, '101,102')
-- 配置文件：crm.awsbedrock.bill-bot.{webhook,secret,list-days}
-- ----------------------------

insert into sys_job (job_name, job_group, invoke_target, cron_expression, misfire_policy, concurrent,
                     status, create_by, create_time, remark)
select 'AWS Bedrock 账单通知（飞书）', 'SYSTEM', 'awsBedrockBillTask.noticeLastSevenDays()', '0 0 10,19 * * ?',
       '3', '1', '0', 'admin', sysdate(), '每日 10:00 / 19:00 推送近 7 天 Bedrock 成本到飞书'
from dual
where not exists (select 1 from sys_job where invoke_target = 'awsBedrockBillTask.noticeLastSevenDays()');
