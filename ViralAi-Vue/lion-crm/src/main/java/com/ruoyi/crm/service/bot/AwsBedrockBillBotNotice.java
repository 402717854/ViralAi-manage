package com.ruoyi.crm.service.bot;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.crm.domain.CrmSupplierAccount;
import com.ruoyi.crm.mapper.CrmSupplierAccountMapper;
import com.ruoyi.crm.service.support.pull.AwsBedrockPullAdapter;
import com.ruoyi.crm.service.support.pull.GatewayPullAdapter;
import com.ruoyi.crm.service.support.pull.GatewayPullAdapterFactory;
import com.ruoyi.crm.service.support.pull.GatewayPullContext;
import com.ruoyi.crm.service.support.pull.GatewayPullRow;

/**
 * AWS Bedrock 账单飞书通知
 *
 * <p>按「渠道账户」逐个调用 {@link AwsBedrockPullAdapter}（Cost Explorer 的
 * {@code GetCostAndUsage}）取区间内的每日成本，按「日期」聚合后通过飞书机器人
 * 以**列表**形式推送，用于日常成本盯盘。</p>
 *
 * <p>口径：默认拉取「当月 1 日 ~ 今天」（合计即当月消耗），正文的每日列表只展示最近
 * {@code list-days} 天（默认 7 天），避免月中之后一条通知膨胀到 30 行。</p>
 *
 * <p>设计要点：</p>
 * <ul>
 *   <li><b>只做通知、不入库</b>：本类的数据不落 {@code gateway_call_log}，
 *       需要入账请走 {@code gatewayCallLogService.pullAndIngest}——那需要客户/模型映射，
 *       与本通知的职责分离。CE 查询是幂等的，重复查询不会产生副作用。</li>
 *   <li><b>账户范围</b>：{@code selectAccountsForPull} 不按渠道过滤，这里按
 *       {@code pullChannel = awsbedrock} 且拉取方式非「文件上传」二次过滤，
 *       否则会把中转站账户也丢给 AWS 适配器，逐个报密钥错误。</li>
 *   <li><b>失败不吞</b>：单个账户失败只降级为该账户一行「拉取失败」，其余账户照常推送；
 *       全部失败或没有可用账户时，先推送再抛 {@link ServiceException}，
 *       让调度中心的任务日志变红，避免「通知没发出去也没人知道」。</li>
 *   <li><b>金额口径</b>：{@code totalFees} 即 CE 的 {@code UnblendedCost}，币种沿用上游返回，
 *       不做汇率换算。</li>
 * </ul>
 *
 * <p>调度入口见 {@code awsBedrockBillTask.noticeLastSevenDays()}（每日 10:00、19:00）。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Component
public class AwsBedrockBillBotNotice
{
    private static final Logger log = LoggerFactory.getLogger(AwsBedrockBillBotNotice.class);

    /** 账期时区：与适配器取日期口径（UTC+8）保持一致 */
    private static final ZoneId BILL_ZONE = ZoneId.of("Asia/Shanghai");

    /** 展示用日期格式 */
    private static final DateTimeFormatter DAY_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** 展示用时间格式 */
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 周一 ~ 周日 */
    private static final String[] WEEK_NAMES = { "周一", "周二", "周三", "周四", "周五", "周六", "周日" };

    /** 拉取方式：文件上传的账户不参与路由拉取 */
    private static final Integer PULL_TYPE_UPLOAD = 2;

    /** 上游未返回币种时的兜底 */
    private static final String DEFAULT_CURRENCY = "USD";

    /** 金额展示精度：常规两位；不足一分时给六位，避免小额账单被显示成 0.00 */
    private static final BigDecimal CENT = new BigDecimal("0.01");

    private static final int MONEY_SCALE_NORMAL = 2;

    private static final int MONEY_SCALE_TINY = 6;

    /** 飞书 webhook 连接/读取超时（毫秒） */
    private static final int BOT_CONNECT_TIMEOUT = 3000;
    private static final int BOT_READ_TIMEOUT = 5000;

    /** 纯文本降级版的分段线 */
    private static final String TEXT_DIVIDER = "────────────────";

    @Autowired
    private GatewayPullAdapterFactory gatewayPullAdapterFactory;

    @Autowired
    private CrmSupplierAccountMapper crmSupplierAccountMapper;

    /** 飞书机器人 webhook 地址 */
    @Value("${crm.awsbedrock.bill-bot.webhook:}")
    private String feiShuBotWebhook;

    /** 飞书机器人加签密钥，为空表示未开启加签 */
    @Value("${crm.awsbedrock.bill-bot.secret:}")
    private String feiShuBotSk;

    /** 列表展示的天数（拉取区间可以是整月，但正文只列最近这些天） */
    @Value("${crm.awsbedrock.bill-bot.list-days:7}")
    private int listDays;

    /** 是否使用交互卡片推送；关闭或卡片被拒时自动降级为纯文本 */
    @Value("${crm.awsbedrock.bill-bot.card:true}")
    private boolean cardEnabled;

    /**
     * 拉取当月账单并推送飞书（默认入口）
     *
     * <p>默认区间为「当月 1 日 ~ 今天」，合计按当月消耗统计；正文的每日列表只展示最近
     * {@code list-days} 天（默认 7 天），避免满月 30 天把通知刷屏。
     * 当日数据在 Cost Explorer 侧可能尚未结算完，文案里会标注，不当作漏单。</p>
     */
    public void noticeLastSevenDays()
    {
        noticeLastSevenDays(null, null);
    }

    /**
     * 拉取账单并推送飞书（可指定天数与账户）
     *
     * <p>不传天数时取「当月 1 日 ~ 今天」；显式传天数时按「今天往前 N-1 天 ~ 今天」，
     * 此时正文合计口径随之变为「区间合计」而不是「当月合计」。</p>
     *
     * @param days 统计天数（含当天），可为空；为空或不大于 0 时按当月统计
     * @param supplierAccountIds 账户ID集合，可为空；为空表示范围内全部启用账户
     */
    public void noticeLastSevenDays(Integer days, List<Long> supplierAccountIds)
    {
        LocalDate today = LocalDate.now(BILL_ZONE);
        LocalDate startDay = days != null && days > 0 ? today.minusDays(days - 1L) : today.withDayOfMonth(1);
        getAwsBedrockBillNotice(null, supplierAccountIds, toStartOfDay(startDay), toEndOfDay(today));
    }

    /**
     * 拉取指定区间账单并推送飞书
     *
     * @param supplierId 渠道ID，可为空（为空表示全部渠道下的 AWS 账户）
     * @param supplierAccountIds 账户ID集合，可为空（为空表示范围内全部启用账户）
     * @param start 起始时间（含）
     * @param end 结束时间（含）
     */
    public void getAwsBedrockBillNotice(Long supplierId, List<Long> supplierAccountIds, Date start, Date end)
    {
        if (start == null || end == null)
        {
            throw new ServiceException("AWS Bedrock 账单通知的统计区间不能为空");
        }
        if (start.after(end))
        {
            throw new ServiceException("AWS Bedrock 账单通知的起始时间不能晚于结束时间");
        }

        List<CrmSupplierAccount> accounts = resolveAccounts(supplierId, supplierAccountIds);
        List<AccountBill> bills = new ArrayList<>(accounts.size());
        int success = 0;
        for (CrmSupplierAccount account : accounts)
        {
            AccountBill bill = new AccountBill(account);
            try
            {
                GatewayPullAdapter adapter = gatewayPullAdapterFactory.get(AwsBedrockPullAdapter.CHANNEL);
                GatewayPullContext context = buildContext(account, adapter, start, end);
                List<GatewayPullRow> rows = adapter.pull(context);
                fill(bill, rows);
                success++;
                log.info("AWS Bedrock 账单拉取成功，账户={}（ID={}），区间 {} ~ {}，明细 {} 条，合计 {}",
                        account.getAccountName(), account.getId(), toDay(start), toDay(end), bill.rowCount,
                        bill.total().toPlainString());
            }
            catch (Exception e)
            {
                // 单个账户失败不影响其它账户推送，但必须落到通知正文里，否则等于静默丢账
                bill.error = StringUtils.isEmpty(e.getMessage()) ? e.getClass().getSimpleName() : e.getMessage();
                log.error("AWS Bedrock 账单拉取失败，账户=" + account.getAccountName()
                        + "（ID=" + account.getId() + "）", e);
            }
            bills.add(bill);
        }

        String text = buildMessage(start, end, bills);
        send(text, buildCard(start, end, bills));

        if (success == 0)
        {
            // 通知已经发出（正文含失败原因），这里抛出让调度日志可见，避免「每天都发但每天都没数据」
            throw new ServiceException(accounts.isEmpty() ? "AWS Bedrock 账单通知：未找到启用中的 awsbedrock 渠道账户"
                    : "AWS Bedrock 账单通知：全部账户拉取失败，共 " + accounts.size() + " 个");
        }
    }

    /**
     * 解析参与通知的账户
     *
     * <p>{@code selectAccountsForPull} 的语义是「全部启用账户」，不区分渠道，
     * 因此这里必须按适配器渠道与拉取方式过滤，不能直接遍历。</p>
     *
     * @param supplierId 渠道ID，可为空
     * @param supplierAccountIds 账户ID集合，可为空；为空表示不限账户
     * @return 账户清单（无匹配时返回空列表）
     */
    private List<CrmSupplierAccount> resolveAccounts(Long supplierId, List<Long> supplierAccountIds)
    {
        List<CrmSupplierAccount> all = crmSupplierAccountMapper.selectAccountsForPull(supplierId,
                supplierAccountIds);
        if (CollectionUtils.isEmpty(all))
        {
            log.warn("AWS Bedrock 账单通知：没有查到任何可拉取的渠道账户（渠道ID={}，账户ID={}）", supplierId,
                    supplierAccountIds);
            return new ArrayList<>();
        }
        List<CrmSupplierAccount> matched = new ArrayList<>();
        for (CrmSupplierAccount account : all)
        {
            if (account == null || StringUtils.isEmpty(account.getPullChannel()))
            {
                continue;
            }
            if (!AwsBedrockPullAdapter.CHANNEL.equalsIgnoreCase(account.getPullChannel().trim()))
            {
                continue;
            }
            // 文件上传方式与路由拉取互斥，密钥可能压根没配
            if (PULL_TYPE_UPLOAD.equals(account.getPullType()))
            {
                log.info("AWS Bedrock 账单通知：账户 {}（ID={}）拉取方式为文件上传，跳过", account.getAccountName(),
                        account.getId());
                continue;
            }
            matched.add(account);
        }
        if (matched.isEmpty())
        {
            log.warn("AWS Bedrock 账单通知：查到 {} 个账户，但没有 pullChannel=awsbedrock 的可用账户", all.size());
        }
        return matched;
    }

    /**
     * 构建拉取上下文
     *
     * @param account 账户
     * @param adapter 适配器
     * @param start 起始时间
     * @param end 结束时间
     * @return 上下文
     */
    private GatewayPullContext buildContext(CrmSupplierAccount account, GatewayPullAdapter adapter, Date start,
            Date end)
    {
        GatewayPullContext context = new GatewayPullContext();
        context.setAccount(account);
        context.setStart(start);
        context.setEnd(end);
        context.setUrl(gatewayPullAdapterFactory.resolveUrl(account.getPullUrl(), adapter));
        context.setPageSize(100);
        context.setMaxPages(200);
        context.setConnectTimeout(5000);
        context.setReadTimeout(60000);
        return context;
    }

    /**
     * 把流水行按日期累加到账户账单
     *
     * @param bill 账户账单
     * @param rows 流水行
     */
    private void fill(AccountBill bill, List<GatewayPullRow> rows)
    {
        if (CollectionUtils.isEmpty(rows))
        {
            return;
        }
        for (GatewayPullRow row : rows)
        {
            LocalDate day = resolveRowDay(row);
            if (day == null)
            {
                log.warn("AWS Bedrock 账单通知：流水 {} 的日期无法解析，已跳过", row.getUpstreamId());
                continue;
            }
            BigDecimal cost = row.getTotalFees() == null ? BigDecimal.ZERO : row.getTotalFees();
            bill.dayCosts.merge(day, cost, BigDecimal::add);
            bill.rowCount++;
            String currency = resolveRowCurrency(row);
            if (StringUtils.isNotEmpty(currency) && DEFAULT_CURRENCY.equals(bill.currency))
            {
                bill.currency = currency;
            }
        }
    }

    /**
     * 取流水所属日期
     *
     * <p>优先读适配器写进 {@code raw_price_detail} 的原始账期字符串，保证与 AWS 账单日一致；
     * 原始明细被截断或缺失时退回 {@code callTime}（适配器按 UTC 自然日零点落库）。</p>
     *
     * @param row 流水行
     * @return 日期，无法解析返回 null
     */
    private LocalDate resolveRowDay(GatewayPullRow row)
    {
        String raw = row.getRawPriceDetail();
        if (StringUtils.isNotEmpty(raw))
        {
            try
            {
                JSONObject detail = JSON.parseObject(raw);
                String date = detail == null ? null : detail.getString("date");
                if (StringUtils.isNotEmpty(date))
                {
                    return LocalDate.parse(date.trim());
                }
            }
            catch (Exception e)
            {
                // 截断后的 JSON 或格式变化都落这里，退回 callTime 即可，不阻断通知
                log.debug("AWS Bedrock 账单通知：原始明细解析失败，改用 callTime，内容={}", raw);
            }
        }
        Date callTime = row.getCallTime();
        return callTime == null ? null : callTime.toInstant().atZone(ZoneOffset.UTC).toLocalDate();
    }

    /**
     * 取流水币种
     *
     * @param row 流水行
     * @return 币种，取不到返回 null
     */
    private String resolveRowCurrency(GatewayPullRow row)
    {
        String raw = row.getRawPriceDetail();
        if (StringUtils.isEmpty(raw))
        {
            return null;
        }
        try
        {
            JSONObject detail = JSON.parseObject(raw);
            return detail == null ? null : detail.getString("currency");
        }
        catch (Exception e)
        {
            return null;
        }
    }

    /**
     * 组装通知正文（列表形式）
     *
     * <p>三段结构：头部说明「拉取区间 / 列表区间」，中间是每日列表，末尾是合计。
     * 拉取区间可以是一个整月，但每日列表只列最近 {@code list-days} 天，
     * 否则月中以后一条通知会膨胀到 30 行。</p>
     *
     * @param start 起始时间
     * @param end 结束时间
     * @param bills 各账户账单
     * @return 纯文本
     */
    private String buildMessage(Date start, Date end, List<AccountBill> bills)
    {
        LocalDate startDay = toDay(start);
        LocalDate endDay = toDay(end);
        LocalDate today = LocalDate.now(BILL_ZONE);
        long days = startDay.until(endDay).getDays() + 1;
        // 拉取区间恰好是「当月 1 日 ~ 今天」时，合计按「当月」口径描述，否则按「区间」描述，
        // 避免把「近 7 天」的金额误标成当月消耗
        boolean monthly = startDay.equals(today.withDayOfMonth(1)) && endDay.equals(today);
        String periodLabel = monthly ? "当月" : "区间";

        int span = listDays > 0 ? listDays : 7;
        LocalDate listEnd = endDay;
        LocalDate listStart = listEnd.minusDays(span - 1L);
        if (listStart.isBefore(startDay))
        {
            // 当月不足 7 天时整段展示，不跨到上月
            listStart = startDay;
        }
        long listSpan = listStart.until(listEnd).getDays() + 1;

        StringBuilder sb = new StringBuilder(512);
        sb.append("【AWS Bedrock 账单提醒】\n");
        sb.append("拉取区间：").append(startDay).append(" ~ ").append(endDay);
        if (monthly)
        {
            sb.append("（当月，共 ").append(days).append(" 天）\n");
        }
        else
        {
            sb.append("（共 ").append(days).append(" 天）\n");
        }
        sb.append("列表展示：").append(listStart).append(" ~ ").append(listEnd).append("（近 ").append(listSpan)
                .append(" 天）\n");
        sb.append("生成时间：").append(LocalDateTime.now(BILL_ZONE).format(TIME_FORMAT)).append('\n');

        if (bills.isEmpty())
        {
            sb.append('\n').append(TEXT_DIVIDER).append('\n');
            sb.append("未找到启用中的 awsbedrock 渠道账户，请先在「渠道账户」中配置 Access Key / Secret Key");
            return sb.toString();
        }

        BigDecimal grandTotal = BigDecimal.ZERO;
        int success = 0;
        boolean multiple = bills.size() > 1;
        for (AccountBill bill : bills)
        {
            sb.append('\n').append(TEXT_DIVIDER).append('\n');
            sb.append("账户 ").append(StringUtils.isEmpty(bill.account.getAccountName()) ? "未命名账户"
                    : bill.account.getAccountName()).append("（ID ").append(bill.account.getId()).append("）\n");

            if (bill.error != null)
            {
                sb.append("- 拉取失败：").append(bill.error).append('\n');
                continue;
            }
            success++;
            grandTotal = grandTotal.add(bill.total());

            for (LocalDate day = listStart; !day.isAfter(listEnd); day = day.plusDays(1))
            {
                BigDecimal cost = bill.dayCosts.getOrDefault(day, BigDecimal.ZERO);
                sb.append("- ").append(day).append(" ").append(weekName(day));
                if (day.equals(today))
                {
                    sb.append("（未结算完）");
                }
                sb.append("：").append(money(cost, bill.currency)).append('\n');
            }
            if (bill.rowCount == 0)
            {
                sb.append("- 区间内无 Bedrock 消费流水\n");
            }
            if (multiple)
            {
                sb.append(periodLabel).append("小计：").append(money(bill.total(), bill.currency)).append('\n');
            }
        }

        if (success > 0)
        {
            sb.append('\n').append(TEXT_DIVIDER).append('\n');
            sb.append(periodLabel).append("合计：").append(money(grandTotal, currencyOf(bills)));
            sb.append('\n').append("日均：").append(money(grandTotal.divide(BigDecimal.valueOf(days), 6,
                    RoundingMode.HALF_UP), currencyOf(bills)));
        }
        sb.append('\n').append(TEXT_DIVIDER).append('\n');
        sb.append("数据来源：AWS Cost Explorer · UnblendedCost（未混合成本）");
        return sb.toString();
    }

    /**
     * 组装交互卡片
     *
     * <p>结构：头部标题栏（有账户失败时转橙色）→ 概览四宫格 → 各账户日明细（左日期、右金额，
     * 用 {@code column_set} 保证金额右对齐）→ 合计 → 数据来源脚注。
     * 只用经典卡片的稳定字段（config / header / div / fields / column_set / hr / note），
     * 不依赖卡片 2.0 的新 schema，兼容性最好。</p>
     *
     * @param start 起始时间
     * @param end 结束时间
     * @param bills 各账户账单
     * @return 卡片结构，可直接放进 webhook 请求体的 {@code card} 字段
     */
    private Map<String, Object> buildCard(Date start, Date end, List<AccountBill> bills)
    {
        LocalDate startDay = toDay(start);
        LocalDate endDay = toDay(end);
        LocalDate today = LocalDate.now(BILL_ZONE);
        long days = startDay.until(endDay).getDays() + 1;
        boolean monthly = startDay.equals(today.withDayOfMonth(1)) && endDay.equals(today);
        String periodLabel = monthly ? "当月" : "区间";

        int span = listDays > 0 ? listDays : 7;
        LocalDate listEnd = endDay;
        LocalDate listStart = listEnd.minusDays(span - 1L);
        if (listStart.isBefore(startDay))
        {
            listStart = startDay;
        }
        long listSpan = listStart.until(listEnd).getDays() + 1;

        BigDecimal grandTotal = BigDecimal.ZERO;
        int success = 0;
        boolean anyError = false;
        for (AccountBill bill : bills)
        {
            if (bill.error != null)
            {
                anyError = true;
                continue;
            }
            success++;
            grandTotal = grandTotal.add(bill.total());
        }

        Map<String, Object> card = new LinkedHashMap<>();
        card.put("config", Collections.singletonMap("wide_screen_mode", true));

        Map<String, Object> header = new LinkedHashMap<>();
        // 有失败账户时用橙色标题，一眼能看出这条通知不完整
        header.put("template", anyError ? "orange" : "blue");
        header.put("title", plainText(monthly ? "AWS Bedrock 账单 · 当月累计" : "AWS Bedrock 账单提醒"));
        card.put("header", header);

        List<Object> elements = new ArrayList<>();
        elements.add(fieldsDiv(new String[][] {
                { "拉取区间", startDay + " ~ " + endDay },
                { monthly ? "当月天数" : "区间天数", days + " 天" },
                { "列表展示", listStart + " ~ " + listEnd + "（近 " + listSpan + " 天）" },
                { "生成时间", LocalDateTime.now(BILL_ZONE).format(TIME_FORMAT) } }));
        elements.add(hr());

        if (bills.isEmpty())
        {
            elements.add(div(wrapGrey("未找到启用中的 awsbedrock 渠道账户，请先在「渠道账户」中配置 Access Key / Secret Key")));
        }

        boolean multiple = bills.size() > 1;
        for (AccountBill bill : bills)
        {
            String name = StringUtils.isEmpty(bill.account.getAccountName()) ? "未命名账户" : bill.account.getAccountName();
            StringBuilder title = new StringBuilder("**").append(name).append("**　")
                    .append(wrapGrey("ID " + bill.account.getId()));
            if (multiple && bill.error == null)
            {
                title.append("　").append(periodLabel).append("小计 **").append(money(bill.total(), bill.currency))
                        .append("**");
            }
            elements.add(div(title.toString()));

            if (bill.error != null)
            {
                elements.add(div(wrapRed("拉取失败") + " " + bill.error));
                elements.add(hr());
                continue;
            }

            for (LocalDate day = listStart; !day.isAfter(listEnd); day = day.plusDays(1))
            {
                BigDecimal cost = bill.dayCosts.getOrDefault(day, BigDecimal.ZERO);
                StringBuilder left = new StringBuilder(day.format(DAY_FORMAT)).append("　").append(weekName(day));
                if (day.equals(today))
                {
                    left.append("　").append(wrapGrey("未结算完"));
                }
                elements.add(amountRow(left.toString(), money(cost, bill.currency)));
            }
            if (bill.rowCount == 0)
            {
                elements.add(div(wrapGrey("区间内无 Bedrock 消费流水")));
            }
            elements.add(hr());
        }

        if (success > 0)
        {
            StringBuilder summary = new StringBuilder(periodLabel).append("合计　**")
                    .append(money(grandTotal, currencyOf(bills))).append("**　日均　")
                    .append(money(grandTotal.divide(BigDecimal.valueOf(days), 6, RoundingMode.HALF_UP),
                            currencyOf(bills)));
            elements.add(div(summary.toString()));
        }

        Map<String, Object> note = new LinkedHashMap<>();
        note.put("tag", "note");
        note.put("elements", Collections.singletonList(markdown("数据来源：AWS Cost Explorer · UnblendedCost（未混合成本）")));
        elements.add(note);

        card.put("elements", elements);
        return card;
    }

    /**
     * 卡片文本节点
     *
     * @param tag 文本类型（plain_text / lark_md）
     * @param content 内容
     * @return 节点
     */
    private Map<String, Object> textNode(String tag, String content)
    {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("tag", tag);
        node.put("content", content);
        return node;
    }

    /**
     * 纯文本节点（不解析 markdown）
     *
     * @param content 内容
     * @return 节点
     */
    private Map<String, Object> plainText(String content)
    {
        return textNode("plain_text", content);
    }

    /**
     * markdown 节点
     *
     * @param content 内容
     * @return 节点
     */
    private Map<String, Object> markdown(String content)
    {
        return textNode("lark_md", content);
    }

    /**
     * markdown 文本块
     *
     * @param markdown 内容
     * @return div 节点
     */
    private Map<String, Object> div(String markdown)
    {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("tag", "div");
        node.put("text", markdown(markdown));
        return node;
    }

    /**
     * 两列短字段块（每行两个，自动换行）
     *
     * @param fields 键值对数组
     * @return div 节点
     */
    private Map<String, Object> fieldsDiv(String[][] fields)
    {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("tag", "div");
        List<Object> items = new ArrayList<>(fields.length);
        for (String[] field : fields)
        {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("is_short", true);
            item.put("text", markdown("**" + field[0] + "**\n" + field[1]));
            items.add(item);
        }
        node.put("fields", items);
        return node;
    }

    /**
     * 分割线
     *
     * @return hr 节点
     */
    private Map<String, Object> hr()
    {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("tag", "hr");
        return node;
    }

    /**
     * 一行「日期 + 金额」，金额列右对齐
     *
     * @param left 左侧文本（日期、星期）
     * @param amount 右侧金额
     * @return column_set 节点
     */
    private Map<String, Object> amountRow(String left, String amount)
    {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("tag", "column_set");
        row.put("flex_mode", "none");
        List<Object> columns = new ArrayList<>(2);
        columns.add(column(3, true, div(left)));
        columns.add(column(0, false, div("**" + amount + "**")));
        row.put("columns", columns);
        return row;
    }

    /**
     * 卡片列
     *
     * @param weight 权重（仅 weighted 列生效）
     * @param weighted true 按权重撑开；false 按内容自适应宽度
     * @param element 列内元素
     * @return column 节点
     */
    private Map<String, Object> column(int weight, boolean weighted, Map<String, Object> element)
    {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("tag", "column");
        node.put("width", weighted ? "weighted" : "auto");
        if (weighted)
        {
            node.put("weight", weight);
        }
        node.put("vertical_align", "center");
        node.put("elements", Collections.singletonList(element));
        return node;
    }

    /**
     * 灰色文本（卡片 markdown 只认 red / green / grey 三色）
     *
     * @param content 内容
     * @return 带标签的文本
     */
    private String wrapGrey(String content)
    {
        return "<font color='grey'>" + content + "</font>";
    }

    /**
     * 红色文本
     *
     * @param content 内容
     * @return 带标签的文本
     */
    private String wrapRed(String content)
    {
        return "<font color='red'>" + content + "</font>";
    }

    /**
     * 取汇总币种：多币种时用「/」连接，避免把 USD 与 CNY 直接相加后标错符号
     *
     * @param bills 账户账单
     * @return 币种
     */
    private String currencyOf(List<AccountBill> bills)
    {
        StringBuilder sb = new StringBuilder();
        for (AccountBill bill : bills)
        {
            if (bill.error != null || StringUtils.isEmpty(bill.currency))
            {
                continue;
            }
            if (sb.indexOf(bill.currency) >= 0)
            {
                continue;
            }
            if (sb.length() > 0)
            {
                sb.append('/');
            }
            sb.append(bill.currency);
        }
        return sb.length() == 0 ? DEFAULT_CURRENCY : sb.toString();
    }

    /**
     * 金额格式化（带千分位）
     *
     * <p>账单动辄四位数，{@code $11288.45} 不如 {@code $11,288.45} 好读。
     * 不足一分的小额（如 {@code $0.000123}）保留六位小数，避免被四舍五入成 0.00。</p>
     *
     * @param amount 金额
     * @param currency 币种
     * @return 带币种符号的金额
     */
    private String money(BigDecimal amount, String currency)
    {
        BigDecimal value = amount == null ? BigDecimal.ZERO : amount;
        int scale = value.signum() != 0 && value.abs().compareTo(CENT) < 0 ? MONEY_SCALE_TINY : MONEY_SCALE_NORMAL;
        String plain = value.setScale(scale, RoundingMode.HALF_UP).toPlainString();
        boolean negative = plain.startsWith("-");
        if (negative)
        {
            plain = plain.substring(1);
        }
        int dot = plain.indexOf('.');
        String intPart = dot < 0 ? plain : plain.substring(0, dot);
        String fracPart = dot < 0 ? "" : plain.substring(dot);
        StringBuilder grouped = new StringBuilder(intPart.length() + intPart.length() / 3);
        for (int i = 0; i < intPart.length(); i++)
        {
            if (i > 0 && (intPart.length() - i) % 3 == 0)
            {
                grouped.append(',');
            }
            grouped.append(intPart.charAt(i));
        }
        return (negative ? "-" : "") + symbol(currency) + grouped + fracPart;
    }

    /**
     * 币种符号
     *
     * @param currency 币种
     * @return 符号，未知币种返回「币种 」（带空格）
     */
    private String symbol(String currency)
    {
        if (StringUtils.isEmpty(currency) || "USD".equalsIgnoreCase(currency))
        {
            return "$";
        }
        if ("CNY".equalsIgnoreCase(currency) || "RMB".equalsIgnoreCase(currency))
        {
            return "¥";
        }
        return currency.toUpperCase() + " ";
    }

    /**
     * 星期名
     *
     * @param day 日期
     * @return 周一 ~ 周日
     */
    private String weekName(LocalDate day)
    {
        return WEEK_NAMES[day.getDayOfWeek().getValue() - 1];
    }

    /**
     * 推送飞书消息：优先交互卡片，失败自动降级为纯文本
     *
     * <p>卡片被平台拒绝的原因很多（租户关闭卡片能力、机器人类型不支持、字段不兼容），
     * 这类失败不能把通知整条丢掉，因此卡片发送异常时改用纯文本再发一次。
     * 两次请求各自重新加签，避免复用已过期的时间戳。</p>
     *
     * @param text 纯文本正文（降级用）
     * @param card 交互卡片结构
     */
    private void send(String text, Map<String, Object> card)
    {
        if (StringUtils.isEmpty(feiShuBotWebhook))
        {
            log.warn("AWS Bedrock 账单通知：未配置 crm.awsbedrock.bill-bot.webhook，跳过推送，正文如下：\n{}", text);
            return;
        }
        if (cardEnabled && card != null)
        {
            try
            {
                Map<String, Object> cardPayload = newPayload();
                cardPayload.put("msg_type", "interactive");
                cardPayload.put("card", card);
                post(cardPayload);
                log.info("AWS Bedrock 账单通知已推送飞书（交互卡片）");
                return;
            }
            catch (Exception e)
            {
                log.warn("AWS Bedrock 账单通知：卡片推送失败，降级为纯文本重试。原因：{}", e.getMessage());
            }
        }
        Map<String, Object> textPayload = newPayload();
        textPayload.put("msg_type", "text");
        textPayload.put("content", Collections.singletonMap("text", text));
        post(textPayload);
        log.info("AWS Bedrock 账单通知已推送飞书（纯文本）");
    }

    /**
     * 构造请求体骨架，开启加签时带上 timestamp 与 sign
     *
     * <p>加签规则：{@code HmacSHA256(key = timestamp + "\n" + secret, data = "")} 再 Base64。
     * 未配置密钥时不带签名参数，兼容未加签的机器人。</p>
     *
     * @return 请求体（已含 msg_type 之前的部分）
     */
    private Map<String, Object> newPayload()
    {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (StringUtils.isNotEmpty(feiShuBotSk))
        {
            long timestamp = System.currentTimeMillis() / 1000L;
            payload.put("timestamp", String.valueOf(timestamp));
            payload.put("sign", sign(timestamp, feiShuBotSk.trim()));
        }
        return payload;
    }

    /**
     * 真正发出 HTTP 请求，非 0 业务码一律抛异常交给调用方处理
     *
     * @param payload 请求体
     */
    private void post(Map<String, Object> payload)
    {
        String body = JSON.toJSONString(payload);
        HttpURLConnection connection = null;
        try
        {
            connection = (HttpURLConnection) new URL(feiShuBotWebhook.trim()).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(BOT_CONNECT_TIMEOUT);
            connection.setReadTimeout(BOT_READ_TIMEOUT);
            connection.setDoOutput(true);
            connection.setDoInput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            try (OutputStream out = connection.getOutputStream())
            {
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }
            int status = connection.getResponseCode();
            String response = read(connection, status);
            if (status != HttpURLConnection.HTTP_OK)
            {
                throw new ServiceException("飞书机器人推送失败，HTTP " + status + "，响应：" + response);
            }
            // 飞书版本差异：新版返回 code/msg，旧版返回 StatusCode/StatusMessage，两者都要认
            JSONObject json = JSON.parseObject(response);
            Integer code = json == null ? null : json.getInteger("code");
            if (code == null)
            {
                code = json == null ? null : json.getInteger("StatusCode");
            }
            if (code != null && code != 0)
            {
                throw new ServiceException("飞书机器人推送被拒绝，响应：" + response);
            }
            log.info("飞书机器人响应：{}", response);
        }
        catch (IOException e)
        {
            throw new ServiceException("飞书机器人推送异常：" + e.getMessage());
        }
        finally
        {
            if (connection != null)
            {
                connection.disconnect();
            }
        }
    }

    /**
     * 读取响应体（错误走 errorStream）
     *
     * @param connection 连接
     * @param status HTTP 状态
     * @return 响应文本
     * @throws IOException 读流失败
     */
    private String read(HttpURLConnection connection, int status) throws IOException
    {
        InputStream stream = status >= HttpURLConnection.HTTP_BAD_REQUEST ? connection.getErrorStream()
                : connection.getInputStream();
        if (stream == null)
        {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8)))
        {
            String line;
            while ((line = reader.readLine()) != null)
            {
                sb.append(line);
            }
        }
        return sb.toString();
    }

    /**
     * 计算飞书加签
     *
     * @param timestamp 秒级时间戳
     * @param secret 加签密钥
     * @return Base64 签名
     */
    private String sign(long timestamp, String secret)
    {
        try
        {
            String stringToSign = timestamp + "\n" + secret;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(stringToSign.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getEncoder().encodeToString(mac.doFinal(new byte[0]));
        }
        catch (Exception e)
        {
            throw new ServiceException("飞书机器人加签失败：" + e.getMessage());
        }
    }

    /**
     * 时间转日期（账期时区）
     *
     * @param date 时间
     * @return 日期
     */
    private LocalDate toDay(Date date)
    {
        return date.toInstant().atZone(BILL_ZONE).toLocalDate();
    }

    /**
     * 日期转当日 00:00:00
     *
     * @param day 日期
     * @return 时间
     */
    private Date toStartOfDay(LocalDate day)
    {
        return Date.from(day.atStartOfDay(BILL_ZONE).toInstant());
    }

    /**
     * 日期转当日 23:59:59
     *
     * @param day 日期
     * @return 时间
     */
    private Date toEndOfDay(LocalDate day)
    {
        return Date.from(day.atTime(23, 59, 59).atZone(BILL_ZONE).toInstant());
    }

    /**
     * 单账户账单：按日累加的成本
     */
    private static final class AccountBill
    {
        /** 账户 */
        private final CrmSupplierAccount account;

        /** 日期 → 成本，按日期升序 */
        private final Map<LocalDate, BigDecimal> dayCosts = new TreeMap<>();

        /** 币种 */
        private String currency = DEFAULT_CURRENCY;

        /** 失败原因，成功为 null */
        private String error;

        /** 明细条数 */
        private int rowCount;

        private AccountBill(CrmSupplierAccount account)
        {
            this.account = account;
        }

        /**
         * 区间合计
         *
         * @return 成本合计
         */
        private BigDecimal total()
        {
            BigDecimal total = BigDecimal.ZERO;
            for (BigDecimal cost : dayCosts.values())
            {
                total = total.add(cost);
            }
            return total;
        }
    }
}
