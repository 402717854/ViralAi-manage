package com.ruoyi.crm.service.support.pull;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.alibaba.fastjson2.JSON;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.crm.domain.CrmSupplierAccount;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.costexplorer.CostExplorerClient;
import software.amazon.awssdk.services.costexplorer.model.*;

/**
 * AWS Bedrock 成本流水拉取
 *
 * <p>数据源不是 HTTP 接口，而是 Cost Explorer（CE）的 {@code GetCostAndUsage}：
 * 按「天 × 用量类型 × 关联账户」聚合，过滤 {@code SERVICE = Amazon Bedrock}，
 * 取 {@code UnblendedCost} 与 {@code UsageQuantity}。</p>
 *
 * <p>与中转站适配器的关键差异：</p>
 * <ul>
 *   <li><b>鉴权走 SDK</b>：账户 {@code apiKey} 存 Access Key ID，{@code accountPwd} 存
 *       Secret Access Key；也兼容在 {@code apiKey} 里写成 {@code AK:SK}（冒号/竖线/逗号分隔），
 *       此时 {@code accountPwd} 可留空。密钥只从账户取，不在代码里写死。</li>
 *   <li><b>「接口地址」填区域代码</b>：CE 是签名调用，没有 URL。{@code pull_url} 留空走
 *       {@code us-east-1}（CE 的全局端点，能覆盖所有区域的 Bedrock 用量）；填写时必须是区域代码
 *       （如 {@code us-east-1}、{@code eu-central-1}），填 URL 会直接报错，不做静默兜底。</li>
 *   <li><b>区间语义</b>：CE 的 {@code End} 是<b>排他</b>的，这里按 UTC 自然日取整，
 *       并把结束日 +1 天，保证「起始 00:00:00 ~ 结束 23:59:59」这种闭区间不会漏掉最后一天。</li>
 *   <li><b>没有单次调用流水</b>：CE 只有按日聚合的金额与用量，因此 {@code upstreamId} 用
 *       「日期|用量类型|关联账户」合成，天然幂等——同一区间重复拉取只会命中唯一索引，
 *       不会重复入账。</li>
 *   <li><b>没有调用方维度</b>：只能把关联账户 ID 作为 {@code upstreamUser}，
 *       客户靠 {@code crm_gateway_pull_map} 按关联账户或账户默认客户映射。</li>
 * </ul>
 *
 * <p>字段口径：{@code totalFees} 取未混合成本（UnblendedCost，即 AWS 实际计费），
 * {@code actualFees} 留空，由对账引擎按合同售价折扣推导，避免把成本当成售价。
 * token 数仅在用量类型确属 token 计费（含 {@code Tokens}）时回填，原始
 * {@code usageQuantity / usageType / unit} 一并写入 {@code raw_price_detail} 留档。</p>
 *
 * <p>单次 CE 请求按 11 个月切窗（日粒度查询上限 12 个月），超长区间逐段查询。</p>
 *
 * @author ruoyi
 * @date 2026-12-02
 */
@Component
public class AwsBedrockPullAdapter implements GatewayPullAdapter
{
    private static final Logger log = LoggerFactory.getLogger(AwsBedrockPullAdapter.class);

    /** 适配器标识 */
    public static final String CHANNEL = "awsbedrock";

    /** CE 全局端点区域；Bedrock 用量无论落在哪个区域都能查到 */
    private static final String DEFAULT_REGION = "us-east-1";

    /** 目标服务名，CE 里 Bedrock 的 Service 维度取值 */
    private static final String BEDROCK_SERVICE = "Amazon Bedrock";

    private static final String METRIC_COST = "UnblendedCost";

    private static final String METRIC_USAGE = "UsageQuantity";

    private static final String DIMENSION_SERVICE = "SERVICE";

    private static final String GROUP_USAGE_TYPE = "USAGE_TYPE";

    private static final String GROUP_LINKED_ACCOUNT = "LINKED_ACCOUNT";

    /** gateway_call_log.total_fees 为 decimal(16,6) */
    private static final int FEE_SCALE = 6;

    /** 流水号里上游标识的最大长度（前缀 AWSBEDROCK- 另占 11 位，总长 128） */
    private static final int MAX_UPSTREAM_ID = 100;

    /** 单次 CE 请求的最大跨度：日粒度上限 12 个月，取 11 个月留余量 */
    private static final int MAX_WINDOW_MONTHS = 11;

    /** 区域代码形态：us-east-1 / ap-southeast-2 */
    private static final Pattern REGION_PATTERN = Pattern.compile("^[a-z]{2}(-[a-z]+)+-[0-9]+$");

    /** 用量类型里的区域前缀：USE1-Bedrock Input Tokens → Bedrock Input Tokens */
    private static final Pattern REGION_PREFIX = Pattern.compile(
            "^(USE[12]|EU|EUW[123]|APS[1-7]|APN[1-3]|CAN1|SAE1|MES[1-3]|AFS1|ILC1|US[GW][12]|ME[CS]1|CN[NW]1)-");

    /** apiKey 里合并写 AK/SK 的分隔符 */
    private static final Pattern CREDENTIAL_SEPARATOR = Pattern.compile("^([^:|,\\s]+)[:|,](\\S+)$");

    @Override
    public String channel()
    {
        return CHANNEL;
    }

    /**
     * 无默认地址：CE 走 SDK 签名调用，「接口地址」用于填区域代码，留空即 us-east-1
     *
     * @return 空串
     */
    @Override
    public String defaultUrl()
    {
        return "";
    }

    @Override
    public List<GatewayPullRow> pull(GatewayPullContext context)
    {
        if (context.getStart() == null || context.getEnd() == null)
        {
            throw new ServiceException("拉取区间不能为空（账户ID=" + context.getAccountId() + "）");
        }
        AwsBasicCredentials credentials = resolveCredentials(context);
        Region region = resolveRegion(context);

        LocalDate start = toLocalDate(context.getStart());
        LocalDate endExclusive = toLocalDate(context.getEnd()).plusDays(1);
        if (!start.isBefore(endExclusive))
        {
            throw new ServiceException("拉取起始日期不能晚于结束日期（账户ID=" + context.getAccountId() + "）");
        }

        Map<String, CostBucket> buckets = new LinkedHashMap<>();
        int pages = 0;
        int requests = 0;
        int skipped = 0;
        CrmSupplierAccount account = context.getAccount();
        try (CostExplorerClient client = buildClient(region, credentials, context))
        {
            for (LocalDate[] window : splitWindows(start, endExclusive))
            {
                requests++;
                String nextToken = null;
                do
                {
                    GetCostAndUsageResponse response = client.getCostAndUsage(buildRequest(window[0], window[1], nextToken));
                    collect(response, buckets,account.getAccountName());
                    pages++;
                    nextToken = response == null ? null : response.nextPageToken();
                    if (StringUtils.isNotEmpty(nextToken) && pages >= Math.max(context.getMaxPages(), 1))
                    {
                        // 上游还有下一页但已达保护上限，继续翻会无限循环，停止并告警
                        log.warn("AWS Bedrock 拉取达到最大翻页数 {}，可能有数据未取完，账户ID={}，窗口 {} ~ {}",
                                context.getMaxPages(), context.getAccountId(), window[0], window[1]);
                        nextToken = null;
                    }
                }
                while (StringUtils.isNotEmpty(nextToken));
            }
        }
        catch (SdkException e)
        {
            // 密钥无效、权限不足（ce:GetCostAndUsage）、区域不可用都会走到这里，必须显式抛出，
            // 否则会被上层误判为「区间内没有流水」
            throw new ServiceException("AWS Bedrock 成本查询失败：" + e.getMessage()
                    + "（区域=" + region.id() + "，账户ID=" + context.getAccountId() + "）");
        }

        List<GatewayPullRow> rows = new ArrayList<>(buckets.size());
        for (CostBucket bucket : buckets.values())
        {
            // 金额与用量同时为 0 的组合没有任何对账价值（CE 对无用量维度也会返回 0），直接丢弃
            if (bucket.cost.compareTo(BigDecimal.ZERO) == 0 && bucket.quantity.compareTo(BigDecimal.ZERO) == 0)
            {
                skipped++;
                continue;
            }
            GatewayPullRow row = convert(bucket);
            if (row != null)
            {
                rows.add(row);
            }
        }
        log.info("AWS Bedrock 拉取完成，账户ID={}，区间 {} ~ {}，区域={}，共 {} 个窗口 {} 页，有效 {} 条（跳过零值 {} 条）",
                context.getAccountId(), start, endExclusive.minusDays(1), region.id(), requests, pages, rows.size(),
                skipped);
        return rows;
    }

    /**
     * 构建 CE 客户端
     *
     * @param region 区域
     * @param credentials 凭证
     * @param context 上下文
     * @return 客户端
     */
    private CostExplorerClient buildClient(Region region, AwsBasicCredentials credentials, GatewayPullContext context)
    {
        return CostExplorerClient.builder()
                .region(region)
                .credentialsProvider(StaticCredentialsProvider.create(credentials))
                // 显式指定 URL Connection 客户端：不依赖 Apache HttpClient，且能沿用配置里的超时
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(Duration.ofMillis(Math.max(context.getConnectTimeout(), 1000)))
                        .socketTimeout(Duration.ofMillis(Math.max(context.getReadTimeout(), 1000))))
                .build();
    }

    /**
     * 构建单次查询请求
     *
     * @param start 起始日（含）
     * @param endExclusive 结束日（不含）
     * @param nextToken 翻页令牌，可为空
     * @return 请求
     */
    private GetCostAndUsageRequest buildRequest(LocalDate start, LocalDate endExclusive, String nextToken)
    {
        // 只查 Bedrock：过滤优于分组，避免把账户下其他服务的成本一起拉回来再丢掉
        Expression filter = Expression.builder()
                .dimensions(DimensionValues.builder()
                        .key(DIMENSION_SERVICE)
                        .values(BEDROCK_SERVICE)
                        .build())
                .build();
        GetCostAndUsageRequest.Builder builder = GetCostAndUsageRequest.builder()
                .timePeriod(DateInterval.builder()
                        .start(start.toString())
                        .end(endExclusive.toString())
                        .build())
                .granularity(Granularity.DAILY)
                .metrics(METRIC_COST, METRIC_USAGE)
//                .filter(filter)
                .groupBy(GroupDefinition.builder()
                        .type(GroupDefinitionType.TAG)
                        .key("map-migrated")
                        .build());
        if (StringUtils.isNotEmpty(nextToken))
        {
            builder.nextPageToken(nextToken);
        }
        return builder.build();
    }

    /**
     * 把一次响应累加到按「日期|用量类型|关联账户」聚合的桶里
     *
     * <p>分页之间理论上不会出现重复键，但仍然累加而不是覆盖：CE 在并发写入场景下
     * 偶有相邻页重复返回同一组合，覆盖会漏计金额。</p>
     *
     * @param response 响应
     * @param buckets 聚合桶
     */
    private void collect(GetCostAndUsageResponse response, Map<String, CostBucket> buckets,String account)
    {
        if (response == null || response.resultsByTime() == null)
        {
            return;
        }
        for (ResultByTime byTime : response.resultsByTime())
        {
            String date = byTime.timePeriod() == null ? null : byTime.timePeriod().start();
            if (StringUtils.isEmpty(date) || byTime.groups() == null)
            {
                continue;
            }
            for (Group group : byTime.groups())
            {
                log.info("AwsBedrockPullAdapter.pull,AWS拉取成本消耗响应:{}", JSON.toJSONString(group));
                List<String> keys = group.keys();
                String usageType = keys == null || keys.isEmpty() ? "" : keys.get(0);
                String linkedAccount =account;
                String bucketKey = date + "|" + usageType + "|" + linkedAccount;

                CostBucket bucket = buckets.computeIfAbsent(bucketKey, k -> new CostBucket());
                bucket.date = date;
                bucket.usageType = usageType;
                bucket.linkedAccount = linkedAccount;
                bucket.cost = bucket.cost.add(amount(group, METRIC_COST));
                bucket.quantity = bucket.quantity.add(amount(group, METRIC_USAGE));
                if (StringUtils.isEmpty(bucket.unit))
                {
                    bucket.unit = unit(group, METRIC_USAGE);
                }
                if (StringUtils.isEmpty(bucket.currency))
                {
                    bucket.currency = unit(group, METRIC_COST);
                }
            }
        }
    }

    /**
     * 取指标金额，缺失按 0 处理
     *
     * @param group 分组
     * @param metricName 指标名
     * @return 金额
     */
    private BigDecimal amount(Group group, String metricName)
    {
        MetricValue value = group.metrics() == null ? null : group.metrics().get(metricName);
        if (value == null || StringUtils.isEmpty(value.amount()))
        {
            return BigDecimal.ZERO;
        }
        try
        {
            return new BigDecimal(value.amount().trim());
        }
        catch (NumberFormatException e)
        {
            log.warn("AWS Bedrock 指标 {} 金额无法解析：{}", metricName, value.amount());
            return BigDecimal.ZERO;
        }
    }

    /**
     * 取指标单位
     *
     * @param group 分组
     * @param metricName 指标名
     * @return 单位，缺失返回 null
     */
    private String unit(Group group, String metricName)
    {
        MetricValue value = group.metrics() == null ? null : group.metrics().get(metricName);
        return value == null ? null : value.unit();
    }

    /**
     * 聚合桶转流水行
     *
     * @param bucket 聚合桶
     * @return 流水行，日期无法解析返回 null
     */
    private GatewayPullRow convert(CostBucket bucket)
    {
        Date callTime = toCallTime(bucket.date);
        if (callTime == null)
        {
            log.warn("AWS Bedrock 返回的账期日期无法解析，已跳过：{}", bucket.date);
            return null;
        }
        String variant = resolveVariant(bucket.usageType);
        long tokens = isTokenUsage(bucket.usageType)
                ? bucket.quantity.max(BigDecimal.ZERO).setScale(0, RoundingMode.HALF_UP).longValue()
                : 0L;

        GatewayPullRow row = new GatewayPullRow();
        row.setUpstreamId(buildUpstreamId(bucket));
        // 关联账户即 AWS 侧的账号，作为客户映射键；取不到时为空，回落到账户默认客户
        row.setUpstreamUser(StringUtils.isEmpty(bucket.linkedAccount) ? null : bucket.linkedAccount);
        row.setModelKey(resolveModelKey(bucket.usageType));
        row.setModelVariant(variant);
        row.setCallTime(callTime);
        row.setPromptTokens(isInputSide(variant) ? tokens : 0L);
        row.setCompletionTokens("output".equals(variant) ? tokens : 0L);
        row.setTotalTokens(row.getPromptTokens() + row.getCompletionTokens());
        row.setTotalFees(bucket.cost.setScale(FEE_SCALE, RoundingMode.HALF_UP));
        // actualFees 是「向客户售价」口径，AWS 成本不是售价，留空交对账引擎按合同折扣推导
        row.setActualFees(null);
        row.setCallStatus(1);
        row.setModelType(resolveModelType(bucket.usageType));

        Map<String, Object> detail = GatewayPullSupport.newDetail();
        detail.put("source", CHANNEL);
        detail.put("date", bucket.date);
        detail.put("usageType", bucket.usageType);
        detail.put("linkedAccount", bucket.linkedAccount);
        detail.put("usageQuantity", bucket.quantity.toPlainString());
        detail.put("usageUnit", bucket.unit);
        detail.put("unblendedCost", bucket.cost.toPlainString());
        detail.put("currency", bucket.currency);
        row.setRawPriceDetail(GatewayPullSupport.toRawDetail(detail));
        return row;
    }

    /**
     * 合成上游唯一标识：日期|用量类型|关联账户
     *
     * <p>CE 没有单条流水 ID，只能靠这三个维度定位一次聚合结果；超长时截断并追加原键哈希，
     * 避免不同关联账户截断后撞成同一条而互相覆盖。</p>
     *
     * @param bucket 聚合桶
     * @return 唯一标识
     */
    private String buildUpstreamId(CostBucket bucket)
    {
        String key = bucket.date.replace("-", "") + "|" + bucket.usageType + "|" + bucket.linkedAccount;
        if (key.length() <= MAX_UPSTREAM_ID)
        {
            return key;
        }
        return GatewayPullSupport.truncate(key, MAX_UPSTREAM_ID - 9) + "|" + Integer.toHexString(key.hashCode());
    }

    /**
     * 用量类型转模型标识：去区域前缀与 Bedrock 前缀
     *
     * <p>{@code USE1-Bedrock Input Tokens} → {@code Input Tokens}；
     * 若上游把模型名附在冒号后（{@code ...:Claude 3.5 Sonnet}），保留冒号段供映射区分模型。</p>
     *
     * @param usageType 用量类型
     * @return 模型标识
     */
    private String resolveModelKey(String usageType)
    {
        if (StringUtils.isEmpty(usageType))
        {
            return null;
        }
        String text = REGION_PREFIX.matcher(usageType.trim()).replaceFirst("");
        text = text.replaceFirst("(?i)^bedrock\\s+", "").trim();
        if (StringUtils.isEmpty(text))
        {
            text = usageType.trim();
        }
        return GatewayPullSupport.truncate(text, 120);
    }

    /**
     * 推断计费维度
     *
     * @param usageType 用量类型
     * @return input / output / cache-read / cache-write / throughput，无法判断返回空串
     */
    private String resolveVariant(String usageType)
    {
        if (StringUtils.isEmpty(usageType))
        {
            return "";
        }
        String text = usageType.toLowerCase();
        // 缓存读写属于输入侧计费，必须先于 input 判断，否则会被误归为普通输入
        if (text.contains("cache read") || text.contains("cache_read"))
        {
            return "cache-read";
        }
        if (text.contains("cache write") || text.contains("cache_write"))
        {
            return "cache-write";
        }
        if (text.contains("input"))
        {
            return "input";
        }
        if (text.contains("output"))
        {
            return "output";
        }
        if (text.contains("throughput"))
        {
            return "throughput";
        }
        return "";
    }

    /**
     * 是否输入侧计费
     *
     * @param variant 计费维度
     * @return true 输入侧
     */
    private boolean isInputSide(String variant)
    {
        return "input".equals(variant) || "cache-read".equals(variant) || "cache-write".equals(variant);
    }

    /**
     * 用量类型是否按 token 计费
     *
     * @param usageType 用量类型
     * @return true 按 token 计费
     */
    private boolean isTokenUsage(String usageType)
    {
        return StringUtils.isNotEmpty(usageType) && usageType.toLowerCase().contains("token");
    }

    /**
     * 推断模型类型，仅用于列表展示与排查
     *
     * @param usageType 用量类型
     * @return 模型类型
     */
    private String resolveModelType(String usageType)
    {
        if (StringUtils.isNotEmpty(usageType))
        {
            String text = usageType.toLowerCase();
            if (text.contains("image"))
            {
                return "Image";
            }
            if (text.contains("embedding"))
            {
                return "Embedding";
            }
        }
        return "LLM";
    }

    /**
     * 按天切窗
     *
     * @param start 起始日（含）
     * @param endExclusive 结束日（不含）
     * @return 窗口列表，每项为 [start, endExclusive)
     */
    private List<LocalDate[]> splitWindows(LocalDate start, LocalDate endExclusive)
    {
        List<LocalDate[]> windows = new ArrayList<>();
        LocalDate cursor = start;
        while (cursor.isBefore(endExclusive))
        {
            LocalDate windowEnd = cursor.plusMonths(MAX_WINDOW_MONTHS);
            if (windowEnd.isAfter(endExclusive))
            {
                windowEnd = endExclusive;
            }
            windows.add(new LocalDate[] { cursor, windowEnd });
            cursor = windowEnd;
        }
        return windows;
    }

    /**
     * 时间转日期（UTC 自然日，与 AWS 账单的日边界对齐）
     *
     * @param date 时间
     * @return 日期
     */
    private LocalDate toLocalDate(Date date)
    {
        return date.toInstant().atZone(ZoneOffset.ofHours(8)).toLocalDate();
    }

    /**
     * 账期字符串转时间（当日 00:00:00 UTC）
     *
     * @param date yyyy-MM-dd
     * @return 时间，无法解析返回 null
     */
    private Date toCallTime(String date)
    {
        if (StringUtils.isEmpty(date))
        {
            return null;
        }
        try
        {
            return Date.from(LocalDate.parse(date.trim()).atStartOfDay(ZoneOffset.UTC).toInstant());
        }
        catch (DateTimeParseException e)
        {
            return null;
        }
    }

    /**
     * 解析凭证
     *
     * <p>优先 {@code apiKey = Access Key ID}、{@code accountPwd = Secret Access Key}；
     * 也支持把两者合并写在 {@code apiKey}（{@code AK:SK}），此时 {@code accountPwd} 可留空。</p>
     *
     * @param context 上下文
     * @return 凭证
     */
    private AwsBasicCredentials resolveCredentials(GatewayPullContext context)
    {
        String raw = context.resolveApiKey();
        if (StringUtils.isEmpty(raw))
        {
            throw new ServiceException("渠道账户未配置 apiKey（AWS Access Key ID），无法拉取 AWS Bedrock 成本（账户ID="
                    + context.getAccountId() + "）");
        }
        String accessKey = raw.trim();
        String secretKey = context.getAccount() == null ? null : context.getAccount().getAccountPwd();
        // apiKey 里允许合并写 AK:SK（也兼容竖线/逗号），此时 accountPwd 可留空；
        // 未命中分隔符则 apiKey 单独作为 AK，SK 必须来自 accountPwd——
        // 不能直接 split(":") 取下标，拆开配置时没有冒号会抛 ArrayIndexOutOfBounds
        Matcher matcher = CREDENTIAL_SEPARATOR.matcher(accessKey);
        if (matcher.matches())
        {
            accessKey = matcher.group(1);
            if (StringUtils.isEmpty(secretKey))
            {
                secretKey = matcher.group(2);
            }
        }
        if (StringUtils.isEmpty(secretKey))
        {
            throw new ServiceException("渠道账户未配置 accountPwd（AWS Secret Access Key），无法拉取 AWS Bedrock 成本（账户ID="
                    + context.getAccountId() + "）");
        }
        return AwsBasicCredentials.create(accessKey, secretKey.trim());
    }

    /**
     * 解析区域
     *
     * <p>「接口地址」留空走 us-east-1；填了就必须是区域代码，填 URL 直接报错——
     * SDK 只认区域，静默兜底会让人以为请求打到了自建端点上。</p>
     *
     * @param context 上下文
     * @return 区域
     */
    private Region resolveRegion(GatewayPullContext context)
    {
        String value = context.getUrl();
        if (StringUtils.isEmpty(value))
        {
            return Region.of(DEFAULT_REGION);
        }
        String trimmed = value.trim();
        if (REGION_PATTERN.matcher(trimmed).matches())
        {
            return Region.of(trimmed);
        }
        throw new ServiceException("AWS Bedrock 适配器通过 Cost Explorer SDK 拉取，「接口地址」应填区域代码"
                + "（如 us-east-1），当前值：" + trimmed + "（账户ID=" + context.getAccountId() + "）");
    }

    /**
     * 聚合桶：一天内同一用量类型、同一关联账户的累加结果
     */
    private static final class CostBucket
    {
        /** 账期 yyyy-MM-dd */
        private String date;

        /** 用量类型 */
        private String usageType;

        /** 关联账户 ID */
        private String linkedAccount;

        /** 未混合成本 */
        private BigDecimal cost = BigDecimal.ZERO;

        /** 用量 */
        private BigDecimal quantity = BigDecimal.ZERO;

        /** 用量单位 */
        private String unit;

        /** 币种 */
        private String currency;
    }
}
