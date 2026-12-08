package com.ruoyi.crm.task;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.crm.service.bot.AwsBedrockBillBotNotice;

/**
 * AWS Bedrock 账单飞书通知定时任务
 *
 * <p>sys_job 配置的调用目标（两种写法都支持）：</p>
 * <ul>
 *   <li>{@code awsBedrockBillTask.noticeLastSevenDays()}：拉取「当月 1 日 ~ 今天」，
 *       合计为当月消耗，正文列表展示最近 {@code crm.awsbedrock.bill-bot.list-days} 天（默认 7 天）；</li>
 *   <li>{@code awsBedrockBillTask.noticeLastSevenDays(7L, '101,102')}：改成「近 N 天」口径，
 *       多个账户用逗号分隔（中英文逗号、分号、空格均可），账户串留空表示全部账户。</li>
 * </ul>
 *
 * <p>任务本体在 {@link AwsBedrockBillBotNotice}：拉取区间的每日成本，按日聚合后
 * 以列表推送到飞书群。这里只做参数解析与薄封装，让调度入口留在 {@code task} 包内，
 * 与其它 CRM 任务保持一致。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Component("awsBedrockBillTask")
public class AwsBedrockBillNoticeTask
{
    private static final Logger log = LoggerFactory.getLogger(AwsBedrockBillNoticeTask.class);

    /** 账户ID分隔符：中英文逗号、中英文分号、空白 */
    private static final Pattern ID_SEPARATOR = Pattern.compile("[,，;；\\s]+");

    @Autowired
    private AwsBedrockBillBotNotice awsBedrockBillBotNotice;

    /**
     * 推送当月 AWS Bedrock 账单（默认口径）
     *
     * <p>拉取「当月 1 日 ~ 今天」，合计为当月消耗，列表展示最近 7 天。
     * 异常直接向上抛：RuoYi 调度器会记录到 sys_job_log，失败可见；
     * 单账户失败已在通知正文中体现，不会静默。</p>
     */
    public void noticeLastSevenDays()
    {
        log.info("AWS Bedrock 账单通知任务开始（当月口径，全部账户）");
        awsBedrockBillBotNotice.noticeLastSevenDays();
        log.info("AWS Bedrock 账单通知任务结束");
    }

    /**
     * 推送账单（可指定天数与账户）
     *
     * <p>天数用 Integer 入参，对应调度配置里的裸数字写法
     * {@code awsBedrockBillTask.noticeLastSevenDays(7, '101,102')}：
     * RuoYi 的 {@code JobInvokeUtil} 把不带后缀的数字解析成 Integer。</p>
     *
     * @param days 统计天数（含当天），可为空；为空按「当月 1 日 ~ 今天」，传值则按「近 N 天」
     * @param supplierAccountIds 账户ID串，多个用逗号分隔，可为空；为空表示全部 awsbedrock 账户
     */
    public void noticeLastSevenDays(Integer days, String supplierAccountIds)
    {
        doNotice(days, supplierAccountIds);
    }

    /**
     * 推送账单（可指定天数与账户，天数为 Long）
     *
     * <p>兼容 {@code awsBedrockBillTask.noticeLastSevenDays(7L, '101,102')} 这种带 L 后缀的写法。</p>
     *
     * @param days 统计天数（含当天），可为空；为空按当月口径
     * @param supplierAccountIds 账户ID串，多个用逗号分隔，可为空
     */
    public void noticeLastSevenDays(Long days, String supplierAccountIds)
    {
        doNotice(days == null ? null : days.intValue(), supplierAccountIds);
    }

    /**
     * 解析参数并触发推送
     *
     * @param days 统计天数
     * @param supplierAccountIds 账户ID串
     */
    private void doNotice(Integer days, String supplierAccountIds)
    {
        List<Long> accountIds = parseAccountIds(supplierAccountIds);
        String period = days == null || days <= 0 ? "当月（1 日至今）" : "近 " + days + " 天";
        log.info("AWS Bedrock 账单通知任务开始，区间={}，账户={}", period,
                accountIds.isEmpty() ? "全部" : accountIds);
        awsBedrockBillBotNotice.noticeLastSevenDays(days, accountIds);
        log.info("AWS Bedrock 账单通知任务结束");
    }

    /**
     * 解析账户ID串
     *
     * <p>格式错误直接抛错而不是跳过：调度任务静默忽略一个写错的 ID，
     * 会表现为「某个账户的账单突然不推了」，很难查到。</p>
     *
     * @param supplierAccountIds 账户ID串，可为空
     * @return 账户ID集合，无有效值时返回空集合
     */
    private List<Long> parseAccountIds(String supplierAccountIds)
    {
        List<Long> accountIds = new ArrayList<>();
        if (StringUtils.isEmpty(supplierAccountIds))
        {
            return accountIds;
        }
        for (String token : ID_SEPARATOR.split(supplierAccountIds.trim()))
        {
            if (StringUtils.isEmpty(token))
            {
                continue;
            }
            try
            {
                accountIds.add(Long.valueOf(token.trim()));
            }
            catch (NumberFormatException e)
            {
                throw new ServiceException("账户ID格式错误：「" + token + "」不是数字，多个账户请用逗号分隔，例如 101,102");
            }
        }
        return accountIds;
    }
}
