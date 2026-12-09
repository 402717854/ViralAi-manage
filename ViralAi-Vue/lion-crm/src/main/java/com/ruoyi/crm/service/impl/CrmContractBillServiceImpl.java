package com.ruoyi.crm.service.impl;

import java.math.BigDecimal;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.crm.domain.CrmContract;
import com.ruoyi.crm.domain.CrmContractBill;
import com.ruoyi.crm.domain.CrmContractBillDiff;
import com.ruoyi.crm.domain.CrmContractBillSub;
import com.ruoyi.crm.domain.CrmContractUsage;
import com.ruoyi.crm.domain.CrmCustomerAccountFlow;
import com.ruoyi.crm.domain.CrmSupplier;
import com.ruoyi.crm.dto.CrmBillAuditVo;
import com.ruoyi.crm.dto.CrmBillDailyGroupDto;
import com.ruoyi.crm.dto.CrmBillDiffHandleVo;
import com.ruoyi.crm.dto.CrmBillGenerateResultVo;
import com.ruoyi.crm.dto.CrmBillGenerateVo;
import com.ruoyi.crm.dto.CrmBillGroupDto;
import com.ruoyi.crm.dto.CrmBillSettlePreviewVo;
import com.ruoyi.crm.dto.CrmBillSettleResultVo;
import com.ruoyi.crm.dto.CrmBillSettleVo;
import com.ruoyi.crm.dto.CrmBillUsageItemDto;
import com.ruoyi.crm.dto.CrmContractBillDetailVo;
import com.ruoyi.crm.dto.CrmContractBillDiffDto;
import com.ruoyi.crm.dto.CrmContractBillDto;
import com.ruoyi.crm.dto.CrmContractBillSubDto;
import com.ruoyi.crm.dto.CrmFundChangeCmd;
import com.ruoyi.crm.enums.BillDiffHandleStatusEnum;
import com.ruoyi.crm.enums.ContractBillStatusEnum;
import com.ruoyi.crm.enums.CrmCurrencyEnum;
import com.ruoyi.crm.enums.CustomerFundBizTypeEnum;
import com.ruoyi.crm.enums.UsageMatchStatusEnum;
import com.ruoyi.crm.mapper.CrmContractBillDiffMapper;
import com.ruoyi.crm.mapper.CrmContractBillMapper;
import com.ruoyi.crm.mapper.CrmContractBillSubMapper;
import com.ruoyi.crm.mapper.CrmContractUsageMapper;
import com.ruoyi.crm.mapper.CrmCustomerAccountFlowMapper;
import com.ruoyi.crm.mapper.CrmSupplierMapper;
import com.ruoyi.crm.service.ICrmContractBillService;
import com.ruoyi.crm.service.support.CrmBillCycleUtils;
import com.ruoyi.crm.service.support.CrmBillNoGenerator;
import com.ruoyi.crm.service.support.CrmCustomerFundLedger;
import com.ruoyi.crm.service.support.CrmFinanceDataScope;

/**
 * 对账账单Service实现
 *
 * <p>账单生成后，归属用量回填 {@code bill_id} 即被锁定：后续对账不再重算、
 * 重新匹配也会跳过（需求文档 5.1「账单生成后 usage 只读」）。</p>
 *
 * <p>状态流转：生成 → 待复核 → 复核确认 → 已结算；待复核阶段若存在未处理差异，
 * 可直接标记「差异挂起」，差异处理完毕后重新复核。</p>
 *
 * @author ruoyi
 * @date 2026-11-04
 */
@Service
public class CrmContractBillServiceImpl implements ICrmContractBillService
{
    /** 系统任务生成账单时的默认创建人（admin），避免无登录上下文写入 null */
    private static final Long SYSTEM_USER_ID = 1L;

    /** 结算方式：资金扣减（从客户余额划扣） */
    private static final int SETTLE_BY_FUND = 1;

    /** 结算方式：线下收款（只登记结算结果，不动余额） */
    private static final int SETTLE_BY_OFFLINE = 2;

    @Autowired
    private CrmContractBillMapper crmContractBillMapper;

    @Autowired
    private CrmContractUsageMapper crmContractUsageMapper;

    @Autowired
    private CrmContractBillDiffMapper crmContractBillDiffMapper;

    @Autowired
    private CrmContractBillSubMapper crmContractBillSubMapper;

    @Autowired
    private CrmBillNoGenerator crmBillNoGenerator;

    @Autowired
    private CrmFinanceDataScope crmFinanceDataScope;

    @Autowired
    private CrmCustomerFundLedger crmCustomerFundLedger;

    @Autowired
    private CrmCustomerAccountFlowMapper crmCustomerAccountFlowMapper;

    @Autowired
    private CrmSupplierMapper crmSupplierMapper;

    @Override
    public List<CrmContractBillDto> selectCrmContractBillList(CrmContractBillDto query)
    {
        crmFinanceDataScope.applyScope(query);
        return crmContractBillMapper.selectCrmContractBillList(query);
    }

    @Override
    public List<CrmContractBillSubDto> selectCrmContractBillSubList(CrmContractBillSubDto query)
    {
        // 子账单与父账单共用同一套渠道数据权限，避免从二级页面绕过账单的可见范围
        crmFinanceDataScope.applyScope(query);
        return crmContractBillSubMapper.selectCrmContractBillSubList(query);
    }

    @Override
    public CrmContractBillDetailVo selectCrmContractBillDetail(Long id)
    {
        CrmContractBillDto bill = crmContractBillMapper.selectCrmContractBillDetail(id);
        if (bill == null)
        {
            throw new ServiceException("账单不存在");
        }
        crmFinanceDataScope.assertSupplierAccessible(bill.getSupplierId());

        CrmContractBillDetailVo detail = new CrmContractBillDetailVo();
        detail.setBill(bill);
        // 只取条数，明细由 selectBillUsagePage 分页拉取，避免一次返回整月流水
        detail.setUsageCount(crmContractUsageMapper.countUsageByBillId(id));

        CrmContractBillDiffDto diffQuery = new CrmContractBillDiffDto();
        diffQuery.setSupplierId(bill.getSupplierId());
        diffQuery.setCustomerId(bill.getCustomerId());
        diffQuery.getParams().put("beginTime", formatDateTime(bill.getStartTime()));
        diffQuery.getParams().put("endTime", formatDateTime(bill.getEndTime()));
        List<CrmContractBillDiffDto> diffs = crmContractBillDiffMapper.selectCrmContractBillDiffList(diffQuery);
        detail.setDiffs(diffs);

        int pending = 0;
        for (CrmContractBillDiffDto diff : diffs)
        {
            if (BillDiffHandleStatusEnum.PENDING.getCode().equals(diff.getHandleStatus()))
            {
                pending++;
            }
        }
        detail.setPendingDiffCount(pending);
        return detail;
    }

    @Override
    public void assertBillAccessible(Long id)
    {
        if (id == null)
        {
            throw new ServiceException("账单ID不能为空");
        }
        CrmContractBill bill = crmContractBillMapper.selectCrmContractBillById(id);
        if (bill == null)
        {
            throw new ServiceException("账单不存在");
        }
        crmFinanceDataScope.assertSupplierAccessible(bill.getSupplierId());
    }

    @Override
    public List<CrmBillUsageItemDto> selectBillUsagePage(Long id)
    {
        return crmContractUsageMapper.selectUsageItemByBillId(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CrmBillGenerateResultVo generate(CrmBillGenerateVo vo)
    {
        if (vo == null || vo.getSupplierId() == null)
        {
            throw new ServiceException("渠道不能为空");
        }
        String cycle = CrmBillCycleUtils.normalize(vo.getBillCycle());
        crmFinanceDataScope.assertSupplierAccessible(vo.getSupplierId());
        return generateForSupplier(vo.getSupplierId(), cycle, vo.getRemark());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int audit(CrmBillAuditVo vo)
    {
        if (vo == null || vo.getBillId() == null)
        {
            throw new ServiceException("账单ID不能为空");
        }
        Integer target = vo.getBillStatus();
        if (!ContractBillStatusEnum.CONFIRMED.getCode().equals(target)
                && !ContractBillStatusEnum.DIFF_HANG.getCode().equals(target))
        {
            throw new ServiceException("复核结果只支持「已确认」或「差异挂起」");
        }
        CrmContractBill bill = crmContractBillMapper.selectCrmContractBillById(vo.getBillId());
        if (bill == null)
        {
            throw new ServiceException("账单不存在");
        }
        crmFinanceDataScope.assertSupplierAccessible(bill.getSupplierId());

        Integer current = bill.getBillStatus();
        if (ContractBillStatusEnum.SETTLED.getCode().equals(current))
        {
            throw new ServiceException("已结算的账单不可再复核");
        }
        if (ContractBillStatusEnum.CONFIRMED.getCode().equals(current)
                && ContractBillStatusEnum.CONFIRMED.getCode().equals(target))
        {
            throw new ServiceException("账单已确认，无需重复复核");
        }
        if (ContractBillStatusEnum.CONFIRMED.getCode().equals(target))
        {
            int pending = crmContractBillDiffMapper.countPending(
                    Collections.singletonList(bill.getSupplierId()), bill.getStartTime(), bill.getEndTime());
            if (pending > 0)
            {
                throw new ServiceException("该账期还有 " + pending + " 条待处理差异，请先处理差异或标记为差异挂起");
            }
        }
        String remark = StringUtils.isEmpty(vo.getRemark()) ? bill.getRemark() : vo.getRemark();
        return crmContractBillMapper.updateBillAudit(bill.getId(), target,
                StringUtils.substring(remark, 0, 480), currentUserId(), new Date());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CrmBillSettleResultVo settle(Long billId, CrmBillSettleVo vo)
    {
        if (billId == null)
        {
            throw new ServiceException("账单ID不能为空");
        }
        CrmContractBill bill = crmContractBillMapper.selectCrmContractBillById(billId);
        if (bill == null)
        {
            throw new ServiceException("账单不存在");
        }
        crmFinanceDataScope.assertSupplierAccessible(bill.getSupplierId());
        if (ContractBillStatusEnum.SETTLED.getCode().equals(bill.getBillStatus()))
        {
            throw new ServiceException("账单已结算，请勿重复操作");
        }
        if (!ContractBillStatusEnum.CONFIRMED.getCode().equals(bill.getBillStatus()))
        {
            throw new ServiceException("仅「已确认」的账单可以结算");
        }

        int settleType = (vo == null || vo.getSettleType() == null) ? SETTLE_BY_FUND : vo.getSettleType();
        if (settleType != SETTLE_BY_FUND && settleType != SETTLE_BY_OFFLINE)
        {
            throw new ServiceException("结算方式不合法");
        }

        BigDecimal billAmount = bill.getTotalSellAmount() == null ? BigDecimal.ZERO : bill.getTotalSellAmount();
        BigDecimal settledAmount = (vo == null || vo.getSettledAmount() == null) ? billAmount : vo.getSettledAmount();
        // 符号必须与账单一致：正账单不能填负数（否则会把扣款变成退款），负数账单必须填负数
        if (billAmount.compareTo(BigDecimal.ZERO) > 0 && settledAmount.compareTo(BigDecimal.ZERO) < 0)
        {
            throw new ServiceException("实结金额不能为负数");
        }
        if (billAmount.compareTo(BigDecimal.ZERO) < 0 && settledAmount.compareTo(BigDecimal.ZERO) > 0)
        {
            throw new ServiceException("负数账单的实结金额必须为负数");
        }
        String remark = vo == null || StringUtils.isEmpty(vo.getRemark()) ? bill.getRemark() : vo.getRemark();

        CrmCustomerAccountFlow flow = null;
        if (settleType == SETTLE_BY_FUND && settledAmount.compareTo(BigDecimal.ZERO) != 0)
        {
            boolean isReverse = settledAmount.compareTo(BigDecimal.ZERO) < 0;
            CustomerFundBizTypeEnum bizType = isReverse
                    ? CustomerFundBizTypeEnum.REVERSE : CustomerFundBizTypeEnum.SETTLE_DEDUCT;
            // 扣款账户由账单币种决定：美元账单只扣美元账户，人民币账单只扣人民币账户，
            // 余额不足直接失败，不做任何跨币种抵扣
            CrmFundChangeCmd cmd = CrmFundChangeCmd.of(bill.getCustomerId(), bill.getCurrency(),
                    bizType.getCode(), bill.getId(), settledAmount.abs());
            cmd.setBizNo(bill.getBillNo());
            cmd.setBillId(bill.getId());
            cmd.setBillNo(bill.getBillNo());
            cmd.setContractId(bill.getContractId());
            cmd.setRemark((isReverse ? "负数账单结算退回 " : "账单结算扣款 ") + bill.getBillNo());
            // 余额不足由账本抛出「客户可用余额不足」，前端据此提示切换线下收款
            flow = crmCustomerFundLedger.change(cmd);
        }

        Date now = new Date();
        int rows = crmContractBillMapper.updateBillSettle(bill.getId(),
                ContractBillStatusEnum.CONFIRMED.getCode(), settleType, settledAmount,
                flow == null ? null : flow.getId(), now, remark);
        if (rows == 0)
        {
            throw new ServiceException("账单状态已变更，请刷新后重试");
        }

        CrmBillSettleResultVo result = new CrmBillSettleResultVo();
        result.setBillId(bill.getId());
        result.setBillNo(bill.getBillNo());
        result.setSettleType(settleType);
        // 回传账单币种，前端提示文案才能带上正确的币种符号
        result.setCurrency(bill.getCurrency());
        result.setBillAmount(billAmount);
        result.setDeductAmount(settledAmount.abs());
        result.setSettleTime(now);
        if (flow != null)
        {
            result.setFundFlowId(flow.getId());
            result.setFundFlowNo(flow.getFlowNo());
            result.setBalanceBefore(flow.getBalanceBefore());
            result.setBalanceAfter(flow.getBalanceAfter());
        }
        return result;
    }

    @Override
    public CrmBillSettlePreviewVo previewSettle(Long billId)
    {
        if (billId == null)
        {
            throw new ServiceException("账单ID不能为空");
        }
        CrmContractBill bill = crmContractBillMapper.selectCrmContractBillById(billId);
        if (bill == null)
        {
            throw new ServiceException("账单不存在");
        }
        crmFinanceDataScope.assertSupplierAccessible(bill.getSupplierId());

        CrmBillSettlePreviewVo preview = new CrmBillSettlePreviewVo();
        preview.setBillId(bill.getId());
        preview.setBillNo(bill.getBillNo());
        preview.setCustomerId(bill.getCustomerId());
        // 预览返回的是「账单币种账户」的余额，前端据此判断资金扣减是否可行
        String currency = CrmCurrencyEnum.normalize(bill.getCurrency());
        preview.setCurrency(currency);
        CrmContractBillDto detail = crmContractBillMapper.selectCrmContractBillDetail(billId);
        preview.setCustomerName(detail == null ? null : detail.getCustomerName());
        preview.setBillAmount(bill.getTotalSellAmount() == null ? BigDecimal.ZERO : bill.getTotalSellAmount());
        preview.setAvailableBalance(crmCustomerFundLedger.availableBalance(bill.getCustomerId(), currency));
        preview.setSettleable(ContractBillStatusEnum.CONFIRMED.getCode().equals(bill.getBillStatus()));
        return preview;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancelSettle(Long billId, String remark)
    {
        if (billId == null)
        {
            throw new ServiceException("账单ID不能为空");
        }
        CrmContractBill bill = crmContractBillMapper.selectCrmContractBillById(billId);
        if (bill == null)
        {
            throw new ServiceException("账单不存在");
        }
        crmFinanceDataScope.assertSupplierAccessible(bill.getSupplierId());
        if (!ContractBillStatusEnum.SETTLED.getCode().equals(bill.getBillStatus()))
        {
            throw new ServiceException("仅「已结算」的账单可以撤销结算");
        }
        String cancelRemark = StringUtils.isNotEmpty(remark) ? remark : "结算撤销";

        // 反查该账单产生的资金流水，按反方向红冲：
        // 正常扣款 → 退款回账户；负数账单退回 → 把钱扣回（余额已被花掉时会因余额不足失败，属预期）
        CrmCustomerAccountFlow origin = crmCustomerAccountFlowMapper
                .selectByBiz(CustomerFundBizTypeEnum.SETTLE_DEDUCT.getCode(), billId);
        if (origin == null)
        {
            origin = crmCustomerAccountFlowMapper
                    .selectByBiz(CustomerFundBizTypeEnum.REVERSE.getCode(), billId);
        }
        if (origin != null)
        {
            boolean wasDeduct = CustomerFundBizTypeEnum.SETTLE_DEDUCT.getCode().equals(origin.getBizType());
            CustomerFundBizTypeEnum reverseType = wasDeduct
                    ? CustomerFundBizTypeEnum.SETTLE_CANCEL : CustomerFundBizTypeEnum.SETTLE_CANCEL_BACK;
            // 按原流水的账户与币种原路退回：合同币种事后被改、或客户账户结构变化，
            // 都不能让这笔退款落到别的账户上
            CrmFundChangeCmd cmd = CrmFundChangeCmd.of(bill.getCustomerId(),
                    origin.getCurrency() == null ? bill.getCurrency() : origin.getCurrency(),
                    reverseType.getCode(), origin.getId(), origin.getAmount());
            cmd.setAccountId(origin.getAccountId());
            cmd.setBizNo(bill.getBillNo());
            cmd.setBillId(bill.getId());
            cmd.setBillNo(bill.getBillNo());
            cmd.setContractId(bill.getContractId());
            cmd.setRemark((wasDeduct ? "结算撤销退回 " : "撤销负数账单退回 ") + bill.getBillNo()
                    + (StringUtils.isNotEmpty(remark) ? "：" + remark : ""));
            crmCustomerFundLedger.change(cmd);
        }

        int rows = crmContractBillMapper.updateBillSettleCancel(billId, cancelRemark);
        if (rows == 0)
        {
            throw new ServiceException("账单状态已变更，请刷新后重试");
        }
    }

    @Override
    public List<CrmContractBillDiffDto> selectDiffList(CrmContractBillDiffDto query)
    {
        crmFinanceDataScope.applyScope(query);
        return crmContractBillDiffMapper.selectCrmContractBillDiffList(query);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int handleDiff(CrmBillDiffHandleVo vo)
    {
        if (vo == null || vo.getDiffId() == null)
        {
            throw new ServiceException("差异ID不能为空");
        }
        BillDiffHandleStatusEnum action = BillDiffHandleStatusEnum.getByCode(vo.getHandleStatus());
        if (action == null || BillDiffHandleStatusEnum.PENDING.equals(action))
        {
            throw new ServiceException("处理方式只支持「调账」「豁免」「驳回」");
        }
        CrmContractBillDiff diff = crmContractBillDiffMapper.selectCrmContractBillDiffEntity(vo.getDiffId());
        if (diff == null)
        {
            throw new ServiceException("差异记录不存在");
        }
        crmFinanceDataScope.assertSupplierAccessible(diff.getSupplierId());
        if (!BillDiffHandleStatusEnum.PENDING.getCode().equals(diff.getHandleStatus()))
        {
            throw new ServiceException("该差异已处理，无需重复操作");
        }
        if (BillDiffHandleStatusEnum.ADJUSTED.equals(action))
        {
            createReverseUsage(diff, vo);
        }
        return crmContractBillDiffMapper.updateDiffHandle(diff.getId(), action.getCode(),
                StringUtils.substring(vo.getHandleRemark(), 0, 480), currentUserId(), new Date());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int generateMonthlyBills(String billCycle)
    {
        String cycle = CrmBillCycleUtils.normalize(billCycle);
        Date[] range = CrmBillCycleUtils.rangeOf(cycle);
        List<Long> supplierIds = crmContractUsageMapper.selectSupplierIdsWithUsage(range[0], range[1]);
        int count = 0;
        for (Long supplierId : supplierIds)
        {
            CrmBillGenerateResultVo result = generateForSupplier(supplierId, cycle, "系统按账期自动生成");
            count += result.getBillCount();
        }
        return count;
    }

    /**
     * 生成指定渠道指定账期的账单
     *
     * <p>口径 B（已确认）：同一合同同账期允许多张账单。已存在账单时本次生成「补充账单」，
     * 只归集尚未入账的用量，账单唯一性由 {@code bill_no} 保证，库里不建
     * {@code (contract_id, supplier_account_id, bill_cycle)} 唯一键。</p>
     *
     * <p>账单按「合同 + 渠道 + 账期」跨账户汇总，{@code supplier_account_id} 固定写 0；
     * 账户维度只作为用量明细的归集维度，不改变出账粒度。</p>
     *
     * @param supplierId 渠道ID
     * @param billCycle 账期
     * @param remark 备注
     * @return 生成结果
     */
    private CrmBillGenerateResultVo generateForSupplier(Long supplierId, String billCycle, String remark)
    {
        Date[] range = CrmBillCycleUtils.rangeOf(billCycle);
        List<CrmBillGroupDto> groups = crmContractUsageMapper.selectBillGroups(supplierId, range[0], range[1]);

        CrmBillGenerateResultVo result = new CrmBillGenerateResultVo();
        result.setSupplierId(supplierId);
        result.setBillCycle(billCycle);
        result.setBillCount(0);
        result.setUsageCount(0);
        result.setSkippedCount(0);
        result.setCurrencyMismatchCount(0);
        result.setWarnings(new ArrayList<>());
        result.setTotalSellAmount(BigDecimal.ZERO);
        result.setTotalOriginalFees(BigDecimal.ZERO);
        result.setTotalCostAmount(BigDecimal.ZERO);
        result.setTotalGrossProfit(BigDecimal.ZERO);
        result.setBills(new ArrayList<>());

        // 渠道币种是本批账单的唯一币种来源；渠道缺失时按人民币兜底，避免整批生成失败
        CrmSupplier supplier = crmSupplierMapper.selectCrmSupplierById(supplierId);
        String supplierCurrency = supplier == null
                ? CrmCurrencyEnum.CNY.getCode() : CrmCurrencyEnum.normalize(supplier.getCurrency());
        result.setCurrency(supplierCurrency);

        Long creator = currentUserId();
        for (CrmBillGroupDto group : groups)
        {
            // 三方一致性校验（账单/合同/渠道）：合同币种与渠道币种不一致时不生成账单，
            // 宁可不出账，也不出一张应收与成本跨币种、金额口径存疑的账单
            String contractCurrency = CrmCurrencyEnum.normalize(group.getCurrency());
            if (!supplierCurrency.equals(contractCurrency))
            {
                result.setCurrencyMismatchCount(result.getCurrencyMismatchCount() + 1);
                result.getWarnings().add(StringUtils.format(
                        "合同ID {} 为{}计费，与渠道【{}】的{}计费不一致，已跳过该合同未生成账单，请先核对渠道与合同币种",
                        group.getContractId(), CrmCurrencyEnum.infoOf(contractCurrency),
                        supplier == null ? String.valueOf(supplierId) : supplier.getName(),
                        CrmCurrencyEnum.infoOf(supplierCurrency)));
                result.setSkippedCount(result.getSkippedCount() + 1);
                continue;
            }
            // 同合同同账期已存在账单时，本次生成的是「补充账单」：只归集尚未入账的用量，
            // 不影响已生成账单的金额与状态（补签合同、网关补推等场景）
            int existBills = crmContractBillMapper.countByContractAndCycle(
                    group.getContractId(), supplierId, billCycle);

            CrmContractBill bill = new CrmContractBill();
            bill.setBillNo(crmBillNoGenerator.generate(supplierId, billCycle));
            bill.setContractId(group.getContractId());
            bill.setCustomerId(group.getCustomerId());
            bill.setSupplierId(supplierId);
            bill.setBillCycle(billCycle);
            // 币种快照：结算只认账单上的币种，合同后续被改也不影响历史账单
            bill.setCurrency(supplierCurrency);
            bill.setStartTime(range[0]);
            bill.setEndTime(range[1]);
            bill.setTotalTokens(group.getTotalTokens() == null ? 0L : group.getTotalTokens());
            // 原始消耗（折扣前）与应收/成本同源同批用量，作为反算折扣的锚点
            bill.setTotalOriginalFees(nullToZero(group.getTotalOriginalFees()));
            bill.setTotalSellAmount(nullToZero(group.getTotalSellAmount()));
            bill.setTotalCostAmount(nullToZero(group.getTotalCostAmount()));
            bill.setTotalGrossProfit(nullToZero(group.getTotalGrossProfit()));
            bill.setBillStatus(ContractBillStatusEnum.WAIT_AUDIT.getCode());
            String billRemark = existBills > 0 ? "补充账单（同账期已有 " + existBills + " 张）" : "";
            if (StringUtils.isNotEmpty(remark))
            {
                billRemark = StringUtils.isEmpty(billRemark) ? remark : billRemark + "；" + remark;
            }
            bill.setRemark(StringUtils.substring(billRemark, 0, 480));
            bill.setCreator(creator);
            bill.setCreateTime(new Date());
            crmContractBillMapper.insertCrmContractBill(bill);

            int usageCount = crmContractUsageMapper.updateBillIdByContract(bill.getId(), group.getContractId(),
                    supplierId, range[0], range[1]);
            if (usageCount == 0)
            {
                // 用量已被并发任务归集，回收本张空账单，避免出现 0 金额账单
                crmContractBillMapper.deleteCrmContractBillById(bill.getId());
                result.setSkippedCount(result.getSkippedCount() + 1);
                continue;
            }

            // 按自然日拆分子账单：统计口径是「本张账单已归集的用量」，与父账单金额同源
            writeDailySubBills(bill, creator);

            result.setBillCount(result.getBillCount() + 1);
            result.setUsageCount(result.getUsageCount() + usageCount);
            result.setTotalSellAmount(result.getTotalSellAmount().add(bill.getTotalSellAmount()));
            result.setTotalOriginalFees(result.getTotalOriginalFees().add(nullToZero(bill.getTotalOriginalFees())));
            result.setTotalCostAmount(result.getTotalCostAmount().add(bill.getTotalCostAmount()));
            result.setTotalGrossProfit(result.getTotalGrossProfit().add(bill.getTotalGrossProfit()));
            result.getBills().add(crmContractBillMapper.selectCrmContractBillDetail(bill.getId()));
        }
        return result;
    }

    /**
     * 按自然日拆分本张账单的子账单
     *
     * <p>统计口径为 {@code crm_contract_usage.bill_id = 父账单ID}，与父账单金额同源：
     * 父账单的汇总来自「未入账用量」，回填 {@code bill_id} 后这批用量已固定，
     * 逐日求和必然等于父账单金额。若不等，说明归集期间台账被并发修改，
     * 直接抛错回滚整批账单——财务场景宁可生成失败，也不能留下父子金额不一致的账。</p>
     *
     * <p>无匹配成功用量的日期不产生子账单，与「不生成 0 金额账单」的既有口径一致。</p>
     *
     * @param bill 已落库的父账单
     * @param creator 创建人
     */
    private void writeDailySubBills(CrmContractBill bill, Long creator)
    {
        List<CrmBillDailyGroupDto> days = crmContractUsageMapper.selectDailyGroupsByBillId(bill.getId());
        if (days.isEmpty())
        {
            throw new ServiceException("账单 " + bill.getBillNo() + " 未归集到任何用量，无法生成按天子账单");
        }

        SimpleDateFormat dayFormat = new SimpleDateFormat("yyyyMMdd");
        Date now = new Date();
        List<CrmContractBillSub> subBills = new ArrayList<>(days.size());
        long tokenSum = 0L;
        BigDecimal sellSum = BigDecimal.ZERO;
        BigDecimal origFeesSum = BigDecimal.ZERO;
        BigDecimal costSum = BigDecimal.ZERO;
        BigDecimal profitSum = BigDecimal.ZERO;

        for (CrmBillDailyGroupDto day : days)
        {
            CrmContractBillSub sub = new CrmContractBillSub();
            // 子账单编号由父账单号派生，父账单号唯一即可保证子账单号唯一，无需再占用序列
            sub.setSubBillNo(bill.getBillNo() + "-D" + dayFormat.format(day.getBillDate()));
            sub.setBillId(bill.getId());
            sub.setBillNo(bill.getBillNo());
            sub.setBillCycle(bill.getBillCycle());
            // 子账单币种一律取父账单，父子不一致会导致按天看图表与账单列表口径分裂
            sub.setCurrency(CrmCurrencyEnum.normalize(bill.getCurrency()));
            sub.setBillDate(day.getBillDate());
            sub.setContractId(bill.getContractId());
            sub.setCustomerId(bill.getCustomerId());
            sub.setSupplierId(bill.getSupplierId());
            // 父账单当前固定写 0，且实体未回填，这里必须兜底，避免 not null 列插入失败
            sub.setSupplierAccountId(bill.getSupplierAccountId() == null ? 0L : bill.getSupplierAccountId());
            sub.setUsageCount(day.getUsageCount() == null ? 0 : day.getUsageCount());
            sub.setTotalTokens(day.getTotalTokens() == null ? 0L : day.getTotalTokens());
            sub.setTotalOriginalFees(nullToZero(day.getTotalOriginalFees()));
            sub.setTotalSellAmount(nullToZero(day.getTotalSellAmount()));
            sub.setTotalCostAmount(nullToZero(day.getTotalCostAmount()));
            sub.setTotalGrossProfit(nullToZero(day.getTotalGrossProfit()));
            sub.setCreator(creator);
            sub.setCreateTime(now);
            subBills.add(sub);

            tokenSum += sub.getTotalTokens();
            sellSum = sellSum.add(sub.getTotalSellAmount());
            origFeesSum = origFeesSum.add(sub.getTotalOriginalFees());
            costSum = costSum.add(sub.getTotalCostAmount());
            profitSum = profitSum.add(sub.getTotalGrossProfit());
        }

        long billTokens = bill.getTotalTokens() == null ? 0L : bill.getTotalTokens();
        BigDecimal billSell = nullToZero(bill.getTotalSellAmount());
        BigDecimal billOrigFees = nullToZero(bill.getTotalOriginalFees());
        BigDecimal billCost = nullToZero(bill.getTotalCostAmount());
        BigDecimal billProfit = nullToZero(bill.getTotalGrossProfit());
        if (tokenSum != billTokens
                || sellSum.compareTo(billSell) != 0
                || origFeesSum.compareTo(billOrigFees) != 0
                || costSum.compareTo(billCost) != 0
                || profitSum.compareTo(billProfit) != 0)
        {
            throw new ServiceException("账单 " + bill.getBillNo() + " 按天拆分后与账单汇总不一致：token "
                    + tokenSum + " / " + billTokens + "，原始消耗 " + origFeesSum + " / " + billOrigFees
                    + "，应收 " + sellSum + " / " + billSell
                    + "，成本 " + costSum + " / " + billCost + "，毛利 " + profitSum + " / " + billProfit);
        }

        crmContractBillSubMapper.batchInsertCrmContractBillSub(subBills);
    }

    /**
     * 差异调账：生成一条反向冲销用量，计入下一账期账单
     *
     * @param diff 差异
     * @param vo 调账参数
     */
    private void createReverseUsage(CrmContractBillDiff diff, CrmBillDiffHandleVo vo)
    {
        CrmContractUsage origin = diff.getUsageId() == null ? null
                : crmContractUsageMapper.selectCrmContractUsageEntity(diff.getUsageId());
        if (origin == null || origin.getContractId() == null)
        {
            throw new ServiceException("该差异没有匹配到合同，无法生成冲销用量，请选择「豁免」或「驳回」");
        }
        BigDecimal sellAmount = vo.getAdjustSellAmount();
        BigDecimal costAmount = vo.getAdjustCostAmount();
        if (sellAmount == null && costAmount == null)
        {
            // 未填金额时默认按原用量全额冲销
            sellAmount = nullToZero(origin.getSellAmount()).negate();
            costAmount = nullToZero(origin.getCostAmount()).negate();
        }
        sellAmount = nullToZero(sellAmount);
        costAmount = nullToZero(costAmount);
        if (sellAmount.compareTo(BigDecimal.ZERO) == 0 && costAmount.compareTo(BigDecimal.ZERO) == 0)
        {
            throw new ServiceException("应收调整额与成本调整额不能同时为 0");
        }

        CrmContractUsage reverse = new CrmContractUsage();
        reverse.setCallNo("ADJ-" + (StringUtils.isEmpty(diff.getCallNo()) ? String.valueOf(diff.getId()) : diff.getCallNo()));
        reverse.setContractId(origin.getContractId());
        reverse.setContractProductId(origin.getContractProductId());
        reverse.setCustomerId(origin.getCustomerId());
        reverse.setSupplierId(origin.getSupplierId());
        reverse.setProductId(origin.getProductId());
        reverse.setProductCode(origin.getProductCode());
        // 冲销用量沿用原用量币种，保证下一账期账单与原账单同币种
        reverse.setCurrency(CrmCurrencyEnum.normalize(origin.getCurrency()));
        long originTokens = origin.getTotalTokens() == null ? 0L : origin.getTotalTokens();
        reverse.setTotalTokens(-originTokens);
        // 消耗费用随冲销取负，保持与 token 的符号一致
        reverse.setTotalFees(nullToZero(origin.getTotalFees()).negate());
        reverse.setActualFees(nullToZero(origin.getActualFees()).negate());
        reverse.setBaseSellPrice(origin.getBaseSellPrice());
        reverse.setSellDiscount(origin.getSellDiscount());
        reverse.setBaseCostPrice(origin.getBaseCostPrice());
        reverse.setCostDiscount(origin.getCostDiscount());
        reverse.setSellAmount(sellAmount);
        reverse.setCostAmount(costAmount);
        reverse.setGrossProfit(sellAmount.subtract(costAmount));
        reverse.setMatchStatus(UsageMatchStatusEnum.SUCCESS.getCode());
        reverse.setMatchMsg("差异调账冲销，差异ID " + diff.getId());
        // 冲销计入当前账期，避免改动已确认的历史账单
        reverse.setCallTime(new Date());
        reverse.setUsageType(1);
        reverse.setRefUsageId(origin.getId());
        reverse.setCreateTime(new Date());
        crmContractUsageMapper.insertCrmContractUsage(reverse);
    }

    /**
     * 当前登录用户ID，定时任务等无上下文场景回退到系统账号
     *
     * @return 用户ID
     */
    private Long currentUserId()
    {
        if (!crmFinanceDataScope.hasLoginContext())
        {
            return SYSTEM_USER_ID;
        }
        return SecurityUtils.getUserId();
    }

    /**
     * null 转 0
     *
     * @param value 金额
     * @return 金额
     */
    private BigDecimal nullToZero(BigDecimal value)
    {
        return value == null ? BigDecimal.ZERO : value;
    }

    /**
     * 格式化时间给查询参数使用
     *
     * @param date 时间
     * @return yyyy-MM-dd HH:mm:ss
     */
    private String formatDateTime(Date date)
    {
        return date == null ? null : new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(date);
    }
}
