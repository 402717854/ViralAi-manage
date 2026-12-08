package com.ruoyi.crm.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.DateUtils;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.common.utils.sign.Md5Utils;
import com.ruoyi.crm.domain.CrmSupplierAccount;
import com.ruoyi.crm.domain.GatewayCallLog;
import com.ruoyi.crm.dto.CrmCustomerSupplierAccountVo;
import com.ruoyi.crm.dto.GatewayCallLogDto;
import com.ruoyi.crm.dto.GatewayCallLogUploadDto;
import com.ruoyi.crm.mapper.CrmContractProductMapper;
import com.ruoyi.crm.mapper.CrmCustomerMapper;
import com.ruoyi.crm.mapper.CrmSupplierAccountMapper;
import com.ruoyi.crm.mapper.GatewayCallLogMapper;
import com.ruoyi.crm.service.IGatewayCallLogService;
import com.ruoyi.crm.service.support.CrmBillCycleUtils;
import com.ruoyi.crm.service.support.CrmFinanceDataScope;
import com.ruoyi.crm.service.support.pull.GatewayPullAdapter;
import com.ruoyi.crm.service.support.pull.GatewayPullAdapterFactory;
import com.ruoyi.crm.service.support.pull.GatewayPullContext;
import com.ruoyi.crm.service.support.pull.GatewayPullMapping;
import com.ruoyi.crm.service.support.pull.GatewayPullMappingLoader;
import com.ruoyi.crm.service.support.pull.GatewayPullRow;
import com.ruoyi.crm.service.support.pull.GatewayPullSupport;

/**
 * 网关调用流水Service实现
 *
 * <p>入库幂等依赖 {@code gateway_call_log.uk_call_no}：重复推送直接跳过并计入 duplicated，
 * 不会重复计费（需求文档第八章风险 1）。</p>
 *
 * <p>拉取按「渠道 + 渠道账户」进行：一个账户 = 一套密钥 + 一种上游协议，
 * 协议差异封装在 {@link GatewayPullAdapter} 的实现里（viralai 中转站、pixverse、通用）。
 * 本类只负责三件与上游无关的事：确定拉取范围、把上游标识映射成本系统主键、
 * 以及统一入库。映射规则见 {@code crm_gateway_pull_map}。</p>
 *
 * <p><b>客户解析不出来的流水不入库</b>：宁可少入库让运维看到「未映射」计数，
 * 也不能把流水挂到一个猜出来的客户头上，那会直接算错账。</p>
 *
 * @author ruoyi
 * @date 2026-11-04
 */
@Service
public class GatewayCallLogServiceImpl implements IGatewayCallLogService
{
    private static final Logger log = LoggerFactory.getLogger(GatewayCallLogServiceImpl.class);

    /** gateway_call_log.product_code 长度 */
    private static final int MAX_PRODUCT_CODE = 64;

    /** gateway_call_log.err_msg 长度 */
    private static final int MAX_ERR_MSG = 500;

    /** gateway_call_log.call_no 长度 */
    private static final int MAX_CALL_NO = 128;

    /** 单次上传的最大数据行数，防止误传超大文件拖垮数据库 */
    private static final int MAX_UPLOAD_ROWS = 20000;

    /** 费用比对与摘要的统一精度，与 gateway_call_log.total_fees(20,8) / actual_fees(10,8) 对齐 */
    private static final int FEE_SCALE = 8;

    /** 业务键查重单次载入的已有流水条数告警阈值（只告警不截断，截断会漏判重复导致重复计费） */
    private static final int DEDUP_WARN_ROWS = 200000;

    /** 行级错误样例上限，避免一次上传把几千条错误塞进响应 */
    private static final int MAX_ROW_ERROR_SAMPLE = 20;

    /** 未映射用户名样例上限，避免一次拉取把几万个用户名塞进响应 */
    private static final int MAX_UNMAPPED_SAMPLE = 20;

    /** 流水拉取方式：2 文件上传（人工上传流水文件，不参与路由拉取） */
    private static final Integer PULL_TYPE_UPLOAD = 2;

    @Autowired
    private GatewayCallLogMapper gatewayCallLogMapper;

    @Autowired
    private CrmSupplierAccountMapper crmSupplierAccountMapper;

    @Autowired
    private CrmCustomerMapper crmCustomerMapper;

    @Autowired
    private CrmContractProductMapper crmContractProductMapper;

    @Autowired
    private CrmFinanceDataScope crmFinanceDataScope;

    @Autowired
    private GatewayPullAdapterFactory gatewayPullAdapterFactory;

    @Autowired
    private GatewayPullMappingLoader gatewayPullMappingLoader;

    /** 每页条数 */
    @Value("${crm.gateway.pull.page-size:100}")
    private int pullPageSize;

    /** 最大翻页数，防止上游分页异常导致死循环 */
    @Value("${crm.gateway.pull.max-pages:200}")
    private int pullMaxPages;

    /** 连接超时（毫秒） */
    @Value("${crm.gateway.pull.connect-timeout:5000}")
    private int pullConnectTimeout;

    /** 读取超时（毫秒） */
    @Value("${crm.gateway.pull.read-timeout:60000}")
    private int pullReadTimeout;

    @Override
    public List<GatewayCallLogDto> selectGatewayCallLogList(GatewayCallLogDto query)
    {
        crmFinanceDataScope.applyScope(query);
        return gatewayCallLogMapper.selectGatewayCallLogList(query);
    }

    @Override
    public Map<String, Object> ingest(List<GatewayCallLog> logs)
    {
        Map<String, Object> result = new HashMap<>();
        int inserted = 0;
        int duplicated = 0;
        int invalid = 0;
        if (logs != null)
        {
            for (GatewayCallLog item : logs)
            {
                if (!isValid(item))
                {
                    invalid++;
                    continue;
                }
                normalize(item);
                try
                {
                    gatewayCallLogMapper.insertGatewayCallLog(item);
                    inserted++;
                }
                catch (DataIntegrityViolationException e)
                {
                    // 唯一索引冲突即重复推送，幂等跳过
                    duplicated++;
                }
            }
        }
        result.put("inserted", inserted);
        result.put("duplicated", duplicated);
        result.put("invalid", invalid);
        result.put("total", inserted + duplicated + invalid);
        return result;
    }

    /**
     * 按渠道 / 渠道账户拉取流水并入库
     *
     * <p>范围规则：只给 accountId 拉该账户；只给 supplierId 拉该渠道下所有启用账户；
     * 都不给拉全部启用账户（定时任务）。单个账户失败不阻断其他账户，但全部失败时抛错，
     * 避免运维看到「成功 0 条」却以为区间内本来就没有流水。</p>
     */
    @Override
    public Map<String, Object> pullAndIngest(String startTime, String endTime, Long supplierId,
                                             Long supplierAccountId)
    {
        Date start = CrmBillCycleUtils.parseStart(startTime);
        Date end = CrmBillCycleUtils.parseEnd(endTime);
        if (start == null || end == null)
        {
            throw new ServiceException("拉取区间不能为空");
        }
        if (start.after(end))
        {
            throw new ServiceException("拉取起始时间不能晚于结束时间");
        }

        List<CrmSupplierAccount> accounts = crmSupplierAccountMapper.selectAccountsForPull(supplierId,
                supplierAccountId == null ? null : Collections.singletonList(supplierAccountId));
        if (accounts == null || accounts.isEmpty())
        {
            throw new ServiceException("未找到可拉取的渠道账户"
                    + (supplierAccountId != null ? "（账户ID=" + supplierAccountId + "）"
                            : supplierId != null ? "（渠道ID=" + supplierId + "，且需为启用状态）"
                                    : "（没有任何启用账户）"));
        }
        if (supplierAccountId != null && supplierId != null)
        {
            CrmSupplierAccount account = accounts.get(0);
            if (!supplierId.equals(account.getSupplierId()))
            {
                throw new ServiceException("账户 " + supplierAccountId + " 不属于渠道 " + supplierId);
            }
        }
        // 映射规则一次载入内存，避免逐条流水查库
        GatewayPullMapping mapping = gatewayPullMappingLoader.load(accounts);

        List<GatewayCallLog> logs = new ArrayList<>();
        List<Map<String, Object>> accountResults = new ArrayList<>();
        Set<String> unmappedUsers = new LinkedHashSet<>();
        Set<String> missingModels = new LinkedHashSet<>();
        int unmapped = 0;
        int missingModel = 0;
        int failed = 0;
        // 拉取方式为「文件上传」的账户不参与路由拉取，单独计数，避免被误判为拉取失败
        int skipped = 0;

        for (CrmSupplierAccount account : accounts)
        {
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("accountId", account.getId());
            one.put("accountName", account.getAccountName());
            one.put("supplierId", account.getSupplierId());
            one.put("pullType", account.getPullType());
            one.put("pullChannel", account.getPullChannel());
            if (PULL_TYPE_UPLOAD.equals(account.getPullType()))
            {
                skipped++;
                one.put("skipped", true);
                one.put("reason", "拉取方式为文件上传，跳过路由拉取");
                accountResults.add(one);
                continue;
            }
            try
            {
                GatewayPullAdapter adapter = gatewayPullAdapterFactory.get(account.getPullChannel());
                GatewayPullContext context = buildContext(account, adapter, start, end);
                List<GatewayPullRow> rows = adapter.pull(context);
                one.put("pulled", rows.size());

                String prefix = callNoPrefix(adapter);
                int accountUnmapped = 0;
                int accountMissingModel = 0;
                int added = 0;
                for (GatewayPullRow row : rows)
                {
                    Long customerId = mapping.resolveCustomerId(account.getSupplierId(), account.getId(),
                            row.getUpstreamUser());
                    if (customerId == null)
                    {
                        accountUnmapped++;
                        if (unmappedUsers.size() < MAX_UNMAPPED_SAMPLE)
                        {
                            unmappedUsers.add(StringUtils.isEmpty(row.getUpstreamUser())
                                    ? ("<账户默认客户未配置:" + account.getId() + ">")
                                    : row.getUpstreamUser());
                        }
                        continue;
                    }
                    String productCode = mapping.resolveProductCode(account.getSupplierId(), account.getId(),
                            row.getModelKey(), row.getModelVariant());
                    if (StringUtils.isEmpty(productCode))
                    {
                        productCode = fallbackProductCode(row);
                    }
                    if (StringUtils.isEmpty(productCode))
                    {
                        accountMissingModel++;
                        if (missingModels.size() < MAX_UNMAPPED_SAMPLE)
                        {
                            missingModels.add(String.valueOf(row.getUpstreamId()));
                        }
                        continue;
                    }
                    logs.add(toCallLog(row, account, customerId, productCode, prefix));
                    added++;
                }
                unmapped += accountUnmapped;
                missingModel += accountMissingModel;
                one.put("added", added);
                one.put("unmapped", accountUnmapped);
                one.put("missingModel", accountMissingModel);
                if (accountUnmapped > 0)
                {
                    log.warn("拉取到 {} 条流水无法确定客户（账户ID={}，账户名={}），请在 crm_gateway_pull_map 补充映射",
                            accountUnmapped, account.getId(), account.getAccountName());
                }
            }
            catch (Exception e)
            {
                // 单账户失败不影响其他账户；错误回填到明细，便于定位是哪个账户的问题
                failed++;
                one.put("error", e.getMessage());
                log.error("渠道账户拉取失败，账户ID={}，账户名={}，渠道={}", account.getId(),
                        account.getAccountName(), account.getPullChannel(), e);
            }
            accountResults.add(one);
        }

        int attempted = accounts.size() - skipped;
        if (attempted == 0)
        {
            // 全部为文件上传账户：不存在可路由拉取的账户，直接给出结论而不是「成功 0 条」
            throw new ServiceException("所选范围内没有采用「路由获取」方式的渠道账户，"
                    + "文件上传方式的账户请到「网关原始流水 - 上传流水」导入流水文件");
        }
        if (failed > 0 && failed == attempted)
        {
            // 首个账户可能被跳过而没有 error，需取第一个真正失败的明细
            Object firstError = null;
            for (Map<String, Object> item : accountResults)
            {
                if (item.get("error") != null)
                {
                    firstError = item.get("error");
                    break;
                }
            }
            throw new ServiceException("全部渠道账户拉取失败，请检查密钥与接口地址，首个错误：" + firstError);
        }

        Map<String, Object> result = ingest(logs);
        result.put("pulled", logs.size() + unmapped + missingModel);
        result.put("unmapped", unmapped);
        result.put("unmappedSample", new ArrayList<>(unmappedUsers));
        result.put("missingModel", missingModel);
        result.put("missingModelSample", new ArrayList<>(missingModels));
        result.put("skipped", skipped);
        result.put("accounts", accountResults);
        result.put("startTime", start);
        result.put("endTime", end);
        log.info("流水拉取完成，区间 {} ~ {}，账户 {} 个（失败 {} 个、文件上传跳过 {} 个），拉取 {} 条，未映射客户 {} 条，"
                        + "缺模型编码 {} 条，入库 {} 条 / 重复 {} 条",
                start, end, accounts.size(), failed, skipped, result.get("pulled"), unmapped, missingModel,
                result.get("inserted"), result.get("duplicated"));
        return result;
    }

    /**
     * 手工上传的流水文件解析结果入库
     *
     * <p>与路由拉取共用同一套模型映射与入库逻辑，差别只有数据来源：
     * 客户由上传界面指定（一个文件归属一个客户，文件里不再带客户标识，
     * 避免多客户混表时归错账）；<b>流水号不由文件提供</b>，改由本方法按行内容派生
     * （见 {@link #buildUploadCallNo}），既保证 {@code uk_call_no} 唯一，也保留重复上传的幂等性；
     * 模型只取「模型标识」列，命中映射即用映射结果，未命中直接以模型标识作为模型编码。
     * 模型解析不出来的行不入库，只计数并给出样例行号。</p>
     *
     * <p><b>去重分两层</b>：第一层是 {@code uk_call_no} 唯一索引（同文件重复行靠流水号序号后缀
     * 区分）；第二层是业务键查重——按客户 + 渠道 + 账户 + 调用时间 + 模型 + token + 费用
     * 载入区间内已入库流水比对（见 {@link #loadExistingBusinessKeys}）。第二层用于兜住
     * 「同一笔流水换文件重导、因格式差异导致流水号摘要不同」的情况，没有它就会重复计费。</p>
     *
     * @param rows 解析后的文件行
     * @param supplierId 流水所属渠道
     * @param supplierAccountId 渠道账户，必填
     * @param customerId 流水归属客户
     * @param fileName 上传文件名
     * @param operator 上传人
     * @return 统计结果
     */
    @Override
    public Map<String, Object> uploadAndIngest(List<GatewayCallLogUploadDto> rows, Long supplierId,
                                               Long supplierAccountId, Long customerId, String fileName,
                                               String operator)
    {
        if (supplierId == null)
        {
            throw new ServiceException("请选择流水所属渠道");
        }
        if (customerId == null)
        {
            throw new ServiceException("请选择流水归属客户");
        }
        if (supplierAccountId == null)
        {
            throw new ServiceException("请选择渠道账户");
        }
        if (crmCustomerMapper.selectCrmCustomerById(customerId) == null)
        {
            throw new ServiceException("客户不存在（客户ID=" + customerId + "）");
        }
        if (rows == null || rows.isEmpty())
        {
            throw new ServiceException("文件没有可解析的数据行，请确认第一行为表头、数据从第二行开始，并使用导入模板的表头名称");
        }
        if (rows.size() > MAX_UPLOAD_ROWS)
        {
            throw new ServiceException("单次最多上传 " + MAX_UPLOAD_ROWS + " 行，当前 " + rows.size()
                    + " 行，请拆分文件后分批上传");
        }
        List<CrmSupplierAccount> accounts = crmSupplierAccountMapper.selectAccountsForPull(supplierId,
                supplierAccountId == null ? null : Collections.singletonList(supplierAccountId));
        if (accounts == null || accounts.isEmpty())
        {
            throw new ServiceException("渠道账户不存在（账户ID=" + supplierAccountId + "）");
        }
        if (!supplierId.equals(accounts.get(0).getSupplierId()))
        {
            throw new ServiceException("账户 " + supplierAccountId + " 不属于渠道 " + supplierId);
        }
        // 客户 → 渠道 → 账户 必须是该客户生效合同明细里的组合，避免流水挂到合同外的渠道账户上导致对账永远匹配不到
        List<CrmCustomerSupplierAccountVo> combos = crmContractProductMapper
                .selectSupplierAccountsByCustomer(customerId);
        if (combos == null || combos.isEmpty())
        {
            throw new ServiceException("该客户没有已签约的合同，无法确认流水的渠道账户；请先在合同中配置渠道与账户明细");
        }
        List<CrmCustomerSupplierAccountVo> channelCombos = combos.stream()
                .filter(item -> supplierId.equals(item.getSupplierId()))
                .collect(Collectors.toList());
        if (channelCombos.isEmpty())
        {
            String names = combos.stream().map(CrmCustomerSupplierAccountVo::getSupplierName)
                    .filter(StringUtils::isNotEmpty).distinct().limit(5).collect(Collectors.joining("、"));
            throw new ServiceException("该客户的合同明细里没有所选渠道，不能上传该渠道的流水"
                    + (StringUtils.isEmpty(names) ? "" : "；合同内渠道：" + names));
        }
        // 历史合同明细可能未绑定账户（supplier_account_id 为空），此时只要求账户属于该渠道
        boolean accountBlank = channelCombos.stream().anyMatch(item -> item.getSupplierAccountId() == null);
        boolean accountMatched = channelCombos.stream()
                .anyMatch(item -> supplierAccountId.equals(item.getSupplierAccountId()));
        if (!accountMatched && !accountBlank)
        {
            String names = channelCombos.stream().map(CrmCustomerSupplierAccountVo::getSupplierAccountName)
                    .filter(StringUtils::isNotEmpty).distinct().limit(5).collect(Collectors.joining("、"));
            throw new ServiceException("所选账户不在该客户于本渠道的合同明细中"
                    + (StringUtils.isEmpty(names) ? "" : "；合同内账户：" + names));
        }
        GatewayPullMapping mapping = gatewayPullMappingLoader.load(mappingAccounts(accounts, supplierId));
        String trace = uploadTrace(fileName, operator);

        List<GatewayCallLog> logs = new ArrayList<>();
        List<String> rowErrors = new ArrayList<>();
        Set<String> missingModels = new LinkedHashSet<>();
        // 内容键 → 文件内出现次数，用于给完全相同的多行追加序号，避免互相顶掉
        Map<String, Integer> callNoSeq = new HashMap<>();
        int invalid = 0;
        int missingModel = 0;
        Date min = null;
        Date max = null;

        // 表头占第 1 行，数据从第 2 行开始，行号用于回报错误位置
        int rowNo = 1;
        for (GatewayCallLogUploadDto row : rows)
        {
            rowNo++;
            if (row == null)
            {
                continue;
            }
            if (row.getCallTime() == null)
            {
                invalid++;
                addRowError(rowErrors, rowNo, "调用时间为空或格式不是 yyyy-MM-dd HH:mm:ss");
                continue;
            }
            // 统一截到秒：MySQL datetime 不保留毫秒，入库存的值与查重键必须同精度才能比中
            Date callTime = truncateToSecond(row.getCallTime());
            String productCode = resolveUploadProductCode(mapping, supplierId, supplierAccountId, row);
            if (StringUtils.isEmpty(productCode))
            {
                missingModel++;
                if (missingModels.size() < MAX_UNMAPPED_SAMPLE)
                {
                    missingModels.add(rowNo + " 行:" + (StringUtils.isEmpty(row.getModelKey()) ? "<空>"
                            : row.getModelKey().trim()));
                }
                continue;
            }
            Integer callStatus = parseCallStatus(row.getCallStatusText());
            // token 先归一：业务键与流水号都用「入库后的值」。总 token 留空时入库会按
            // 输入+输出汇总，若键里仍用空值，重复上传就永远比不中
            long promptTokens = zero(row.getPromptTokens());
            long completionTokens = zero(row.getCompletionTokens());
            long totalTokens = row.getTotalTokens() == null || row.getTotalTokens() <= 0
                    ? promptTokens + completionTokens : row.getTotalTokens();
            GatewayCallLog item = new GatewayCallLog();
            item.setCustomerId(customerId);
            item.setSupplierId(supplierId);
            item.setSupplierAccountId(supplierAccountId);
            item.setProductCode(productCode);
            item.setModelType(StringUtils.trim(row.getModelType()));
            item.setPromptTokens(promptTokens);
            item.setCompletionTokens(completionTokens);
            item.setTotalTokens(totalTokens);
            item.setTotalFees(row.getTotalFees());
            item.setActualFees(row.getActualFees());
            item.setCallTime(callTime);
            item.setCallStatus(callStatus);
            item.setErrMsg(GatewayPullSupport.truncate(StringUtils.trim(row.getErrMsg()), MAX_ERR_MSG));
            item.setRawPriceDetail(trace);
            // 文件不再提供流水号，按行内容派生，重复上传同一行得到同一流水号
            item.setCallNo(buildUploadCallNo(callNoSeq, item, callStatus));
            if (min == null || item.getCallTime().before(min))
            {
                min = item.getCallTime();
            }
            if (max == null || item.getCallTime().after(max))
            {
                max = item.getCallTime();
            }
            logs.add(item);
        }

        // 业务键查重：同一笔流水换文件重导时 call_no 摘要可能不同，唯一索引兜不住，
        // 这里再按业务字段与已入库数据比对一次，命中直接跳过，避免重复计费
        int duplicatedByBiz = 0;
        if (!logs.isEmpty())
        {
            Map<String, Integer> existingKeys = loadExistingBusinessKeys(customerId, supplierId, supplierAccountId,
                    min, max);
            if (!existingKeys.isEmpty())
            {
                Iterator<GatewayCallLog> iterator = logs.iterator();
                while (iterator.hasNext())
                {
                    GatewayCallLog item = iterator.next();
                    String key = businessKey(item);
                    Integer remain = existingKeys.get(key);
                    if (remain != null && remain > 0)
                    {
                        // 逐条核销：库里 1 条而文件里有 2 条相同记录时只砍 1 条，另一条正常入库
                        existingKeys.put(key, remain - 1);
                        iterator.remove();
                        duplicatedByBiz++;
                    }
                }
            }
        }

        Map<String, Object> result = ingest(logs);
        int ingestInvalid = result.get("invalid") == null ? 0 : (Integer) result.get("invalid");
        int ingestDuplicated = result.get("duplicated") == null ? 0 : (Integer) result.get("duplicated");
        result.put("source", "upload");
        // duplicated 口径 = 流水号重复 + 业务键重复，保证「解析 = 入库 + 重复 + 无效 + 缺模型」
        result.put("duplicated", ingestDuplicated + duplicatedByBiz);
        result.put("duplicatedByBiz", duplicatedByBiz);
        result.put("parsed", rows.size());
        // 文件行数与入库校验口径合并，保证「解析 = 入库 + 重复 + 无效 + 缺模型」
        result.put("invalid", invalid + ingestInvalid);
        result.put("missingModel", missingModel);
        result.put("missingModelSample", new ArrayList<>(missingModels));
        result.put("rowErrors", rowErrors);
        result.put("supplierId", supplierId);
        result.put("supplierAccountId", supplierAccountId);
        result.put("customerId", customerId);
        result.put("startTime", min);
        result.put("endTime", max);
        log.info("流水文件上传完成，文件={}，上传人={}，渠道={}，账户={}，客户={}，解析 {} 行，入库 {} 条 / 重复 {} 条"
                        + "（其中业务键重复 {} 条）/ 无效 {} 条 / 缺模型编码 {} 条",
                fileName, operator, supplierId, supplierAccountId, customerId, rows.size(),
                result.get("inserted"), result.get("duplicated"), duplicatedByBiz, result.get("invalid"),
                missingModel);
        return result;
    }

    /**
     * 上传行解析模型编码
     *
     * <p>模板已取消「模型编码」「模型变体」两列，模型只由「模型标识」确定：先按映射规则解析
     * （含「忽略变体」的唯一匹配，兼容规则按变体配置而上游数据无变体的场景），解析不出来
     * 直接以模型标识作为模型编码——这样财务也可以把系统内的 {@code product_code} 直接填在
     * 模型标识列。</p>
     *
     * <p>退化成上游名字而不是空值，是为了让对账引擎给出「模型不在合同内」的明确结论，
     * 运维据此补映射，而不是让流水凭空消失。</p>
     *
     * @param mapping 映射索引
     * @param supplierId 渠道ID
     * @param supplierAccountId 账户ID
     * @param row 文件行
     * @return 模型编码，模型标识为空时返回 null
     */
    private String resolveUploadProductCode(GatewayPullMapping mapping, Long supplierId, Long supplierAccountId,
                                            GatewayCallLogUploadDto row)
    {
        String modelKey = StringUtils.trim(row.getModelKey());
        if (StringUtils.isEmpty(modelKey))
        {
            return null;
        }
        String code = mapping.resolveProductCode(supplierId, supplierAccountId, modelKey, null);
        if (StringUtils.isEmpty(code))
        {
            code = mapping.resolveProductCodeIgnoringVariant(supplierId, supplierAccountId, modelKey);
        }
        if (StringUtils.isEmpty(code))
        {
            code = modelKey;
        }
        return GatewayPullSupport.truncate(code.trim(), MAX_PRODUCT_CODE);
    }

    /**
     * 生成上传流水的流水号
     *
     * <p>上传模板不再提供流水号，改为按行内容派生：{@code UP-调用时间-内容摘要}。摘要覆盖
     * 客户、渠道、账户、调用时间（秒）、模型编码、模型类型、token、费用与调用状态，同一行内容
     * 无论在哪个文件里都得到同一个流水号，{@code uk_call_no} 的幂等能力因此保留——重复上传不会
     * 重复计费。同一文件内出现完全相同的多行时，按出现次序追加 {@code -2}、{@code -3}，
     * 避免把真实存在的多笔同额调用互相顶掉。</p>
     *
     * @param occurrence 内容键 → 文件内已出现次数，跨行累积
     * @param item 已归一化的待入库流水（token、时间均为入库值）
     * @param callStatus 已归一的调用状态
     * @return 流水号，长度远小于 call_no 的 128 上限
     */
    private String buildUploadCallNo(Map<String, Integer> occurrence, GatewayCallLog item, Integer callStatus)
    {
        // 与业务键共用同一套字段，避免两处口径漂移
        String content = businessKey(item) + "|" + item.getModelType() + "|" + callStatus;
        String digest = Md5Utils.hash(content);
        String shortDigest = StringUtils.isEmpty(digest) ? "0"
                : (digest.length() > 16 ? digest.substring(0, 16) : digest);
        StringBuilder callNo = new StringBuilder("UP-");
        callNo.append(DateUtils.parseDateToStr(DateUtils.YYYYMMDDHHMMSS, item.getCallTime())).append('-')
                .append(shortDigest);
        int seen = occurrence.merge(content, 1, Integer::sum);
        if (seen > 1)
        {
            callNo.append('-').append(seen);
        }
        return GatewayPullSupport.truncate(callNo.toString(), MAX_CALL_NO);
    }

    /**
     * 费用文本归一
     *
     * <p>先按库表精度（8 位小数）四舍五入再去尾零：Excel 里的金额小数位可能超过 8 位，
     * 落库会被 decimal(20,8) 截断，不先归一的话上传时的键与库中读出的值永远比不中。</p>
     *
     * @param value 金额
     * @return 文本，空值按 0
     */
    private String feeText(BigDecimal value)
    {
        if (value == null)
        {
            return "0";
        }
        return value.setScale(FEE_SCALE, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    /**
     * 业务键：判定「是否为同一笔流水」的字段组合
     *
     * <p>客户 + 渠道 + 账户 + 调用时间（秒）+ 模型编码 + 输入/输出/总 token + 两项费用。
     * 模板取消流水号后，唯一索引只能拦住摘要完全相同的行；同一笔流水若在两个文件里格式略有
     * 差异（时间带不带毫秒、金额小数位不同），摘要就会不同，靠业务键再兜一次才不会重复计费。</p>
     *
     * @param item 待入库或已入库的流水
     * @return 业务键
     */
    private String businessKey(GatewayCallLog item)
    {
        return businessKey(item.getCustomerId(), item.getSupplierId(), item.getSupplierAccountId(),
                item.getProductCode(), item.getPromptTokens(), item.getCompletionTokens(), item.getTotalTokens(),
                item.getTotalFees(), item.getActualFees(), item.getCallTime());
    }

    /**
     * 业务键（字段级重载）
     *
     * @param customerId 客户ID
     * @param supplierId 渠道ID
     * @param supplierAccountId 账户ID
     * @param productCode 模型编码
     * @param promptTokens 输入token
     * @param completionTokens 输出token
     * @param totalTokens 总token
     * @param totalFees 刊例价费用
     * @param actualFees 折后费用
     * @param callTime 调用时间（秒级）
     * @return 业务键
     */
    private String businessKey(Long customerId, Long supplierId, Long supplierAccountId, String productCode,
                               Long promptTokens, Long completionTokens, Long totalTokens, BigDecimal totalFees,
                               BigDecimal actualFees, Date callTime)
    {
        return customerId + "|" + supplierId + "|" + zero(supplierAccountId) + "|" + seconds(callTime) + "|"
                + (productCode == null ? "" : productCode.trim()) + "|" + zero(promptTokens) + "|"
                + zero(completionTokens) + "|" + zero(totalTokens) + "|" + feeText(totalFees) + "|"
                + feeText(actualFees);
    }

    /**
     * 载入区间内已入库流水的业务键计数
     *
     * <p>一次查询取全区间，避免逐行查库。值是该业务键在库中出现的条数，使用时逐条核销：
     * 库中 1 条、文件里有 2 条相同记录时只跳过 1 条，另一条正常入库，不会凭空少计一笔。</p>
     *
     * <p>刻意不筛 {@code deleted}：已删除的流水同样占用「这笔钱已经入过账」的事实，
     * 重导时放过会造成重复计费；确需恢复请走恢复而不是重传文件。</p>
     *
     * @param customerId 客户ID
     * @param supplierId 渠道ID
     * @param supplierAccountId 账户ID
     * @param start 起始调用时间（含）
     * @param end 结束调用时间（含）
     * @return 业务键 → 已有条数；无数据返回空 Map
     */
    private Map<String, Integer> loadExistingBusinessKeys(Long customerId, Long supplierId, Long supplierAccountId,
                                                          Date start, Date end)
    {
        if (start == null || end == null)
        {
            return Collections.emptyMap();
        }
        List<GatewayCallLog> existing = gatewayCallLogMapper.selectExistingCallLogsForDedup(customerId, supplierId,
                supplierAccountId, start, end);
        if (existing == null || existing.isEmpty())
        {
            return Collections.emptyMap();
        }
        if (existing.size() > DEDUP_WARN_ROWS)
        {
            log.warn("业务键查重载入 {} 条已有流水（客户={}，账户={}，区间 {} ~ {}），区间过大时建议分批上传",
                    existing.size(), customerId, supplierAccountId, start, end);
        }
        Map<String, Integer> keys = new HashMap<>(Math.max(16, existing.size() * 2));
        for (GatewayCallLog item : existing)
        {
            keys.merge(businessKey(item), 1, Integer::sum);
        }
        return keys;
    }

    /**
     * 调用时间截到秒
     *
     * <p>{@code gateway_call_log.call_time} 是 datetime，不保留毫秒；查重键用毫秒会与库中读出的
     * 值错位。另外 MySQL 对带小数的 datetime 做四舍五入，59.999 秒会变成下一秒，
     * 因此入库前统一截断，保证键值与库值一致。</p>
     *
     * @param date 调用时间
     * @return 截到秒的时间；空值原样返回
     */
    private Date truncateToSecond(Date date)
    {
        if (date == null)
        {
            return null;
        }
        long millis = date.getTime();
        return new Date(millis - Math.floorMod(millis, 1000L));
    }

    /**
     * 秒级时间戳
     *
     * @param date 时间
     * @return 秒，空值按 0
     */
    private long seconds(Date date)
    {
        return date == null ? 0L : date.getTime() / 1000L;
    }

    /**
     * 空值归零，与插入语句里 ifnull(col, 0) 的口径保持一致
     *
     * @param value 数值
     * @return 非空数值
     */
    private long zero(Long value)
    {
        return value == null ? 0L : value;
    }

    /**
     * 调用状态归一：兼容 成功/失败、1/0、true/false，留空按成功处理
     *
     * @param text 文件中的状态文本
     * @return 0 失败 / 1 成功
     */
    private Integer parseCallStatus(String text)
    {
        if (StringUtils.isEmpty(text))
        {
            return 1;
        }
        String value = text.trim().toLowerCase();
        if ("0".equals(value) || "失败".equals(value) || "fail".equals(value) || "failed".equals(value)
                || "false".equals(value) || "n".equals(value) || "no".equals(value))
        {
            return 0;
        }
        return 1;
    }

    /**
     * 上传来源标记，写入 raw_price_detail 便于按流水追溯是谁在什么时候上传的
     *
     * @param fileName 文件名
     * @param operator 上传人
     * @return JSON 片段
     */
    private String uploadTrace(String fileName, String operator)
    {
        String file = StringUtils.isEmpty(fileName) ? "" : fileName.replace("\\", "/").replace("\"", "'");
        String user = StringUtils.isEmpty(operator) ? "" : operator.replace("\"", "'");
        String json = "{\"source\":\"manual-upload\",\"file\":\"" + file + "\",\"operator\":\"" + user
                + "\",\"uploadTime\":\"" + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date())
                + "\"}";
        return GatewayPullSupport.truncate(json, MAX_ERR_MSG);
    }

    /**
     * 追加行级错误样例
     *
     * @param rowErrors 错误样例集合
     * @param rowNo 行号
     * @param reason 原因
     */
    private void addRowError(List<String> rowErrors, int rowNo, String reason)
    {
        if (rowErrors.size() < MAX_ROW_ERROR_SAMPLE)
        {
            rowErrors.add("第 " + rowNo + " 行：" + reason);
        }
    }

    /**
     * 映射加载所需的账户清单
     *
     * <p>渠道下没有任何启用账户时仍要能命中渠道级规则，因此塞一个只带 supplierId 的探针账户，
     * 让映射加载器按渠道维度取规则。</p>
     *
     * @param accounts 账户清单，可能为空
     * @param supplierId 渠道ID
     * @return 非空账户清单
     */
    private List<CrmSupplierAccount> mappingAccounts(List<CrmSupplierAccount> accounts, Long supplierId)
    {
        if (accounts != null && !accounts.isEmpty())
        {
            return accounts;
        }
        CrmSupplierAccount probe = new CrmSupplierAccount();
        probe.setSupplierId(supplierId);
        return Collections.singletonList(probe);
    }

    /**
     * 构建拉取上下文
     *
     * @param account 渠道账户
     * @param adapter 适配器
     * @param start 起始时间
     * @param end 结束时间
     * @return 上下文
     */
    private GatewayPullContext buildContext(CrmSupplierAccount account, GatewayPullAdapter adapter,
                                            Date start, Date end)
    {
        GatewayPullContext context = new GatewayPullContext();
        context.setAccount(account);
        context.setStart(start);
        context.setEnd(end);
        context.setUrl(gatewayPullAdapterFactory.resolveUrl(account.getPullUrl(), adapter));
        context.setPageSize(pullPageSize <= 0 ? 100 : pullPageSize);
        context.setMaxPages(pullMaxPages <= 0 ? 200 : pullMaxPages);
        context.setConnectTimeout(pullConnectTimeout);
        context.setReadTimeout(pullReadTimeout);
        return context;
    }

    /**
     * 流水号前缀
     *
     * <p>上游 ID 只在上游内部唯一，加渠道前缀避免不同上游撞车。通用适配器的上游
     * 已经是本系统流水号（上报模式），不能再加前缀，否则同一条流水会因前缀不同重复入账。</p>
     *
     * @param adapter 适配器
     * @return 前缀，通用适配器返回空串
     */
    private String callNoPrefix(GatewayPullAdapter adapter)
    {
        if (adapter == null)
        {
            return "";
        }
        return adapter.channel().toUpperCase() + "-";
    }

    /**
     * 未配置模型映射时的退化编码：模型 + 变体
     *
     * <p>退化成「上游自己的名字」而不是空值，是为了让对账引擎给出「模型不在合同内」的
     * 明确结论，运维据此补映射，而不是让流水凭空消失。</p>
     *
     * @param row 上游行
     * @return 模型编码
     */
    private String fallbackProductCode(GatewayPullRow row)
    {
        if (StringUtils.isEmpty(row.getModelKey()))
        {
            return null;
        }
        String code = row.getModelKey().trim();
        if (StringUtils.isNotEmpty(row.getModelVariant()))
        {
            code = code + "-" + row.getModelVariant().replace('|', '-');
        }
        return GatewayPullSupport.truncate(code, MAX_PRODUCT_CODE);
    }

    /**
     * 上游行组装为本系统流水
     *
     * @param row 上游行
     * @param account 渠道账户
     * @param customerId 已解析的客户ID
     * @param productCode 已解析的模型编码
     * @param prefix 流水号前缀
     * @return 流水
     */
    private GatewayCallLog toCallLog(GatewayPullRow row, CrmSupplierAccount account, Long customerId,
                                     String productCode, String prefix)
    {
        GatewayCallLog item = new GatewayCallLog();
        item.setCallNo(GatewayPullSupport.truncate(prefix + row.getUpstreamId(), 128));
        item.setCustomerId(customerId);
        item.setSupplierId(account.getSupplierId());
        item.setSupplierAccountId(account.getId());
        item.setProductCode(productCode);
        item.setModelType(row.getModelType());
        item.setPromptTokens(row.getPromptTokens());
        item.setCompletionTokens(row.getCompletionTokens());
        item.setTotalTokens(row.getTotalTokens());
        item.setTotalFees(row.getTotalFees());
        item.setActualFees(row.getActualFees());
        item.setCallTime(row.getCallTime());
        item.setCallStatus(row.getCallStatus());
        item.setErrMsg(GatewayPullSupport.truncate(row.getErrMsg(), MAX_ERR_MSG));
        item.setRawPriceDetail(row.getRawPriceDetail());
        return item;
    }

    /**
     * 校验必填字段：流水号、客户、渠道、模型编码、调用时间；渠道账户选填，缺省记为 0（未归属）
     *
     * @param item 流水
     * @return true 合法
     */
    private boolean isValid(GatewayCallLog item)
    {
        return item != null && StringUtils.isNotEmpty(item.getCallNo())
                && item.getCustomerId() != null && item.getSupplierId() != null
                && StringUtils.isNotEmpty(item.getProductCode()) && item.getCallTime() != null;
    }

    /**
     * 补齐缺省字段：token 汇总、调用状态、入库时间、删除标记
     *
     * @param item 流水
     */
    private void normalize(GatewayCallLog item)
    {
        item.setCallNo(item.getCallNo().trim());
        item.setProductCode(item.getProductCode().trim());
        if (item.getSupplierAccountId() == null || item.getSupplierAccountId() <= 0)
        {
            // 网关未上报账户时归入「未归属」，对账按渠道匹配，由匹配引擎判定是否可唯一确定
            item.setSupplierAccountId(0L);
        }
        if (item.getPromptTokens() == null)
        {
            item.setPromptTokens(0L);
        }
        if (item.getCompletionTokens() == null)
        {
            item.setCompletionTokens(0L);
        }
        if (item.getTotalTokens() == null || item.getTotalTokens() <= 0)
        {
            item.setTotalTokens(item.getPromptTokens() + item.getCompletionTokens());
        }
        if (item.getCallStatus() == null)
        {
            item.setCallStatus(1);
        }
        if (item.getCreateTime() == null)
        {
            item.setCreateTime(new Date());
        }
        item.setDeleted(0);
    }
}
