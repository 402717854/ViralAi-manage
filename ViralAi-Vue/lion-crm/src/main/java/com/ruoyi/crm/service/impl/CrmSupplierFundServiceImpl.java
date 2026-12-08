package com.ruoyi.crm.service.impl;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.crm.domain.CrmSupplier;
import com.ruoyi.crm.domain.CrmSupplierFundAccount;
import com.ruoyi.crm.domain.CrmSupplierFundAdjust;
import com.ruoyi.crm.domain.CrmSupplierFundFlow;
import com.ruoyi.crm.domain.CrmSupplierRecharge;
import com.ruoyi.crm.domain.CrmSupplierRefund;
import com.ruoyi.crm.dto.CrmFundAuditVo;
import com.ruoyi.crm.dto.CrmSupplierFundAccountDto;
import com.ruoyi.crm.dto.CrmSupplierFundAdjustVo;
import com.ruoyi.crm.dto.CrmSupplierFundChangeCmd;
import com.ruoyi.crm.dto.CrmSupplierFundCheckVo;
import com.ruoyi.crm.dto.CrmSupplierFundFlowDto;
import com.ruoyi.crm.dto.CrmSupplierFundInitVo;
import com.ruoyi.crm.dto.CrmSupplierFundOptionDto;
import com.ruoyi.crm.dto.CrmSupplierFundRechargeVo;
import com.ruoyi.crm.dto.CrmSupplierFundRefundVo;
import com.ruoyi.crm.dto.CrmSupplierFundSummaryVo;
import com.ruoyi.crm.dto.CrmSupplierRechargeDto;
import com.ruoyi.crm.dto.CrmSupplierRefundDto;
import com.ruoyi.crm.enums.CrmCurrencyEnum;
import com.ruoyi.crm.enums.SupplierFundBizTypeEnum;
import com.ruoyi.crm.mapper.CrmSupplierFundAccountMapper;
import com.ruoyi.crm.mapper.CrmSupplierFundAdjustMapper;
import com.ruoyi.crm.mapper.CrmSupplierFundFlowMapper;
import com.ruoyi.crm.mapper.CrmSupplierMapper;
import com.ruoyi.crm.mapper.CrmSupplierRechargeMapper;
import com.ruoyi.crm.mapper.CrmSupplierRefundMapper;
import com.ruoyi.crm.service.ICrmSupplierFundService;
import com.ruoyi.crm.service.support.CrmSupplierFundDataScope;
import com.ruoyi.crm.service.support.CrmSupplierFundLedger;
import com.ruoyi.crm.service.support.CrmSupplierFundNoGenerator;

/**
 * 渠道资金Service实现
 *
 * <p>资金类写操作一律经过 {@link CrmSupplierFundLedger}，本类只负责业务校验与单据状态流转。
 * 单据状态更新都带「期望状态」条件，并发重复审核时第二次影响行数为 0，据此报错。</p>
 *
 * <p>币种口径：渠道付款/退回/调账<b>一律不接受前端传币种</b>，统一取
 * {@code crm_supplier.currency}。渠道计费币种是币种的唯一事实来源，允许前端传值就会出现
 * 「USD 渠道记入 CNY 账户」的错账。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Service
public class CrmSupplierFundServiceImpl implements ICrmSupplierFundService
{
    /** 付款单：待审核 */
    private static final int RECHARGE_PENDING = 0;

    /** 付款单：已入账 */
    private static final int RECHARGE_POSTED = 1;

    /** 付款单 / 退回单：已驳回 */
    private static final int STATUS_REJECTED = 2;

    /** 退回单：待审批 */
    private static final int REFUND_PENDING = 0;

    /** 退回单：已退回 */
    private static final int REFUND_DONE = 1;

    /** 渠道状态：启用 */
    private static final int SUPPLIER_ENABLED = 1;

    /** 调账方向：调增 */
    private static final int ADJUST_ADD = 1;

    /** 调账方向：调减 */
    private static final int ADJUST_SUB = 2;

    @Autowired
    private CrmSupplierFundAccountMapper crmSupplierFundAccountMapper;

    @Autowired
    private CrmSupplierFundFlowMapper crmSupplierFundFlowMapper;

    @Autowired
    private CrmSupplierRechargeMapper crmSupplierRechargeMapper;

    @Autowired
    private CrmSupplierRefundMapper crmSupplierRefundMapper;

    @Autowired
    private CrmSupplierFundAdjustMapper crmSupplierFundAdjustMapper;

    @Autowired
    private CrmSupplierMapper crmSupplierMapper;

    @Autowired
    private CrmSupplierFundLedger crmSupplierFundLedger;

    @Autowired
    private CrmSupplierFundDataScope crmSupplierFundDataScope;

    @Autowired
    private CrmSupplierFundNoGenerator crmSupplierFundNoGenerator;

    @Override
    public List<CrmSupplierFundAccountDto> selectAccountList(CrmSupplierFundAccountDto query)
    {
        if (StringUtils.isNotEmpty(query.getCurrency()))
        {
            query.setCurrency(CrmCurrencyEnum.normalize(query.getCurrency()));
        }
        crmSupplierFundDataScope.applyScope(query);
        List<CrmSupplierFundAccountDto> list = crmSupplierFundAccountMapper.selectAccountList(query);
        for (CrmSupplierFundAccountDto item : list)
        {
            BigDecimal balance = nvl(item.getBalance());
            BigDecimal frozen = nvl(item.getFrozenAmount());
            item.setAvailableBalance(balance.subtract(frozen));
        }
        return list;
    }

    @Override
    public CrmSupplierFundAccountDto selectAccountDetail(Long supplierId)
    {
        if (supplierId == null)
        {
            throw new ServiceException("渠道ID不能为空");
        }
        crmSupplierFundDataScope.assertSupplierAccessible(supplierId);
        CrmSupplier supplier = requireSupplier(supplierId);
        String currency = CrmCurrencyEnum.normalize(supplier.getCurrency());
        CrmSupplierFundAccountDto detail = crmSupplierFundAccountMapper.selectAccountDetail(supplierId, currency);
        if (detail == null)
        {
            throw new ServiceException("渠道不存在");
        }
        BigDecimal balance = nvl(detail.getBalance());
        BigDecimal frozen = nvl(detail.getFrozenAmount());
        detail.setAvailableBalance(balance.subtract(frozen));
        return detail;
    }

    @Override
    public CrmSupplierFundSummaryVo selectSummary(String currency)
    {
        String normalized = CrmCurrencyEnum.normalize(currency);
        String owner = crmSupplierFundDataScope.scopeOwnerUser();
        CrmSupplierFundSummaryVo summary = crmSupplierFundAccountMapper
                .selectFundSummary(monthStart(), owner, normalized);
        if (summary == null)
        {
            summary = new CrmSupplierFundSummaryVo();
        }
        summary.setCurrency(normalized);
        summary.setTotalBalance(nvl(summary.getTotalBalance()));
        summary.setPendingRechargeCount(crmSupplierRechargeMapper.countPending(owner));
        return summary;
    }

    @Override
    public List<CrmSupplierFundFlowDto> selectFlowList(CrmSupplierFundFlowDto query)
    {
        crmSupplierFundDataScope.applyScope(query);
        List<CrmSupplierFundFlowDto> list = crmSupplierFundFlowMapper.selectFlowList(query);
        for (CrmSupplierFundFlowDto item : list)
        {
            item.setBizTypeName(SupplierFundBizTypeEnum.nameOf(item.getBizType()));
        }
        return list;
    }

    @Override
    public List<CrmSupplierRechargeDto> selectRechargeList(CrmSupplierRechargeDto query)
    {
        crmSupplierFundDataScope.applyScope(query);
        List<CrmSupplierRechargeDto> list = crmSupplierRechargeMapper.selectRechargeList(query);
        for (CrmSupplierRechargeDto item : list)
        {
            item.setPayTypeName(payTypeName(item.getPayType()));
            item.setStatusName(rechargeStatusName(item.getStatus()));
        }
        return list;
    }

    @Override
    public List<CrmSupplierRefundDto> selectRefundList(CrmSupplierRefundDto query)
    {
        crmSupplierFundDataScope.applyScope(query);
        List<CrmSupplierRefundDto> list = crmSupplierRefundMapper.selectRefundList(query);
        for (CrmSupplierRefundDto item : list)
        {
            item.setRefundTypeName(item.getRefundType() != null && item.getRefundType() == 1 ? "原路退回" : "其他方式");
            item.setStatusName(refundStatusName(item.getStatus()));
        }
        return list;
    }

    @Override
    public List<CrmSupplierFundOptionDto> selectSupplierOptions()
    {
        return crmSupplierFundAccountMapper.selectSupplierOptions(crmSupplierFundDataScope.scopeOwnerUser());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String createRecharge(CrmSupplierFundRechargeVo vo)
    {
        if (vo == null || vo.getSupplierId() == null)
        {
            throw new ServiceException("请选择渠道");
        }
        if (vo.getAmount() == null || vo.getAmount().compareTo(BigDecimal.ZERO) <= 0)
        {
            throw new ServiceException("付款金额必须大于 0");
        }
        crmSupplierFundDataScope.assertSupplierAccessible(vo.getSupplierId());
        CrmSupplier supplier = requireSupplier(vo.getSupplierId());
        if (supplier.getStatus() == null || supplier.getStatus() != SUPPLIER_ENABLED)
        {
            throw new ServiceException("渠道已停用，不能登记付款");
        }

        CrmSupplierRecharge recharge = new CrmSupplierRecharge();
        recharge.setRechargeNo(crmSupplierFundNoGenerator.generateRechargeNo());
        recharge.setSupplierId(vo.getSupplierId());
        // 币种恒取渠道计费币种，不接受前端传值
        recharge.setCurrency(CrmCurrencyEnum.normalize(supplier.getCurrency()));
        recharge.setAmount(vo.getAmount());
        recharge.setPayType(vo.getPayType() == null ? 1 : vo.getPayType());
        recharge.setPayAccount(vo.getPayAccount());
        recharge.setReceiverName(StringUtils.isNotEmpty(vo.getReceiverName()) ? vo.getReceiverName()
                : supplier.getName());
        recharge.setReceiverAccount(vo.getReceiverAccount());
        recharge.setPayTime(vo.getPayTime() == null ? new Date() : vo.getPayTime());
        recharge.setBankSerialNo(StringUtils.isNotEmpty(vo.getBankSerialNo()) ? vo.getBankSerialNo().trim() : null);
        recharge.setVoucherUrl(vo.getVoucherUrl());
        recharge.setRemark(vo.getRemark());
        recharge.setStatus(RECHARGE_PENDING);
        recharge.setCreator(currentUserId());
        try
        {
            crmSupplierRechargeMapper.insertRecharge(recharge);
        }
        catch (DuplicateKeyException e)
        {
            throw new ServiceException("该银行流水号已登记过付款单，请勿重复登记");
        }
        return recharge.getRechargeNo();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void auditRecharge(CrmFundAuditVo vo)
    {
        if (vo == null || vo.getId() == null)
        {
            throw new ServiceException("付款单ID不能为空");
        }
        if (vo.getPass() == null)
        {
            throw new ServiceException("请选择审核结果");
        }
        CrmSupplierRecharge recharge = crmSupplierRechargeMapper.selectByIdForUpdate(vo.getId());
        if (recharge == null)
        {
            throw new ServiceException("付款单不存在");
        }
        crmSupplierFundDataScope.assertSupplierAccessible(recharge.getSupplierId());
        if (recharge.getStatus() == null || recharge.getStatus() != RECHARGE_PENDING)
        {
            throw new ServiceException("该付款单已审核，请勿重复操作");
        }
        String remark = StringUtils.isNotEmpty(vo.getRemark()) ? vo.getRemark()
                : (vo.getPass() ? "审核通过" : "审核驳回");

        if (!vo.getPass())
        {
            int rows = crmSupplierRechargeMapper.updateStatus(recharge.getId(), RECHARGE_PENDING,
                    STATUS_REJECTED, currentUserId(), new Date(), remark);
            if (rows == 0)
            {
                throw new ServiceException("付款单状态已变更，请刷新后重试");
            }
            return;
        }

        // 渠道停用只限制「新登记付款」；已付出的钱必须允许审核入账，否则单据永远挂起
        CrmSupplierFundChangeCmd cmd = CrmSupplierFundChangeCmd.of(recharge.getSupplierId(), recharge.getCurrency(),
                SupplierFundBizTypeEnum.RECHARGE.getCode(), recharge.getId(), recharge.getAmount());
        cmd.setBizNo(recharge.getRechargeNo());
        cmd.setRemark("付款入账 " + recharge.getRechargeNo());
        crmSupplierFundLedger.change(cmd);

        int rows = crmSupplierRechargeMapper.updateStatus(recharge.getId(), RECHARGE_PENDING,
                RECHARGE_POSTED, currentUserId(), new Date(), remark);
        if (rows == 0)
        {
            throw new ServiceException("付款单状态已变更，请刷新后重试");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String createRefund(CrmSupplierFundRefundVo vo)
    {
        if (vo == null || vo.getSupplierId() == null)
        {
            throw new ServiceException("请选择渠道");
        }
        if (vo.getAmount() == null || vo.getAmount().compareTo(BigDecimal.ZERO) <= 0)
        {
            throw new ServiceException("退回金额必须大于 0");
        }
        if (StringUtils.isEmpty(vo.getReason()))
        {
            throw new ServiceException("请填写退回原因");
        }
        crmSupplierFundDataScope.assertSupplierAccessible(vo.getSupplierId());
        CrmSupplier supplier = requireSupplier(vo.getSupplierId());
        String currency = CrmCurrencyEnum.normalize(supplier.getCurrency());
        BigDecimal available = crmSupplierFundLedger.availableBalance(vo.getSupplierId(), currency);
        if (vo.getAmount().compareTo(available) > 0)
        {
            throw new ServiceException(CrmCurrencyEnum.infoOf(currency) + "账户可用余额不足，退回金额不能超过 "
                    + available.toPlainString());
        }

        CrmSupplierRefund refund = new CrmSupplierRefund();
        refund.setRefundNo(crmSupplierFundNoGenerator.generateRefundNo());
        refund.setSupplierId(vo.getSupplierId());
        refund.setCurrency(currency);
        refund.setAmount(vo.getAmount());
        refund.setRefundType(vo.getRefundType() == null ? 1 : vo.getRefundType());
        refund.setReceiveName(vo.getReceiveName());
        refund.setReceiveAccount(vo.getReceiveAccount());
        refund.setReceiveBank(vo.getReceiveBank());
        refund.setVoucherNo(vo.getVoucherNo());
        refund.setReason(vo.getReason());
        refund.setStatus(REFUND_PENDING);
        refund.setCreator(currentUserId());
        crmSupplierRefundMapper.insertRefund(refund);
        return refund.getRefundNo();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void auditRefund(CrmFundAuditVo vo)
    {
        if (vo == null || vo.getId() == null)
        {
            throw new ServiceException("退回单ID不能为空");
        }
        if (vo.getPass() == null)
        {
            throw new ServiceException("请选择审批结果");
        }
        CrmSupplierRefund refund = crmSupplierRefundMapper.selectByIdForUpdate(vo.getId());
        if (refund == null)
        {
            throw new ServiceException("退回单不存在");
        }
        crmSupplierFundDataScope.assertSupplierAccessible(refund.getSupplierId());
        if (refund.getStatus() == null || refund.getStatus() != REFUND_PENDING)
        {
            throw new ServiceException("该退回单已审批，请勿重复操作");
        }
        String remark = StringUtils.isNotEmpty(vo.getRemark()) ? vo.getRemark()
                : (vo.getPass() ? "审批通过" : "审批驳回");

        if (!vo.getPass())
        {
            int rows = crmSupplierRefundMapper.updateStatus(refund.getId(), REFUND_PENDING,
                    STATUS_REJECTED, currentUserId(), new Date(), remark);
            if (rows == 0)
            {
                throw new ServiceException("退回单状态已变更，请刷新后重试");
            }
            return;
        }

        // 审批通过才真正扣款：申请时校验过一次，但期间可能已被成本扣减占用，这里必须再校验
        CrmSupplierFundChangeCmd cmd = CrmSupplierFundChangeCmd.of(refund.getSupplierId(), refund.getCurrency(),
                SupplierFundBizTypeEnum.REFUND.getCode(), refund.getId(), refund.getAmount());
        cmd.setBizNo(refund.getRefundNo());
        cmd.setRemark("退回 " + refund.getRefundNo() + "：" + refund.getReason());
        crmSupplierFundLedger.change(cmd);

        int rows = crmSupplierRefundMapper.updateStatus(refund.getId(), REFUND_PENDING,
                REFUND_DONE, currentUserId(), new Date(), remark);
        if (rows == 0)
        {
            throw new ServiceException("退回单状态已变更，请刷新后重试");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CrmSupplierFundFlow adjust(CrmSupplierFundAdjustVo vo)
    {
        if (vo == null || vo.getSupplierId() == null)
        {
            throw new ServiceException("请选择渠道");
        }
        if (vo.getAmount() == null || vo.getAmount().compareTo(BigDecimal.ZERO) <= 0)
        {
            throw new ServiceException("调账金额必须大于 0");
        }
        if (vo.getDirection() == null || (vo.getDirection() != ADJUST_ADD && vo.getDirection() != ADJUST_SUB))
        {
            throw new ServiceException("调账方向只能为调增或调减");
        }
        if (StringUtils.isEmpty(vo.getReason()))
        {
            throw new ServiceException("请填写调账原因");
        }
        crmSupplierFundDataScope.assertSupplierAccessible(vo.getSupplierId());
        CrmSupplier supplier = requireSupplier(vo.getSupplierId());

        CrmSupplierFundAdjust adjust = new CrmSupplierFundAdjust();
        adjust.setAdjustNo(crmSupplierFundNoGenerator.generateAdjustNo());
        adjust.setSupplierId(vo.getSupplierId());
        adjust.setCurrency(CrmCurrencyEnum.normalize(supplier.getCurrency()));
        adjust.setAmount(vo.getAmount());
        adjust.setDirection(vo.getDirection());
        adjust.setReason(vo.getReason());
        adjust.setVoucherUrl(vo.getVoucherUrl());
        adjust.setCreator(currentUserId());
        crmSupplierFundAdjustMapper.insertAdjust(adjust);

        SupplierFundBizTypeEnum bizType = vo.getDirection() == ADJUST_ADD
                ? SupplierFundBizTypeEnum.ADJUST_ADD : SupplierFundBizTypeEnum.ADJUST_SUB;
        CrmSupplierFundChangeCmd cmd = CrmSupplierFundChangeCmd.of(vo.getSupplierId(), adjust.getCurrency(),
                bizType.getCode(), adjust.getId(), vo.getAmount());
        cmd.setBizNo(adjust.getAdjustNo());
        cmd.setRemark(vo.getReason());
        return crmSupplierFundLedger.change(cmd);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int importInitBalance(CrmSupplierFundInitVo vo)
    {
        if (vo == null || vo.getItems() == null || vo.getItems().isEmpty())
        {
            throw new ServiceException("导入明细不能为空");
        }
        int success = 0;
        for (CrmSupplierFundInitVo.Item item : vo.getItems())
        {
            if (item == null || item.getSupplierId() == null)
            {
                throw new ServiceException("导入明细存在未选择渠道的行");
            }
            BigDecimal amount = item.getAmount() == null ? BigDecimal.ZERO : item.getAmount();
            if (amount.compareTo(BigDecimal.ZERO) < 0)
            {
                throw new ServiceException("期初余额不能为负数");
            }
            CrmSupplier supplier = requireSupplier(item.getSupplierId());
            if (amount.compareTo(BigDecimal.ZERO) == 0)
            {
                // 0 期初不生成流水，避免制造无意义记录
                continue;
            }
            String currency = CrmCurrencyEnum.normalize(supplier.getCurrency());
            CrmSupplierFundAccount account = crmSupplierFundLedger.ensureAccount(item.getSupplierId(), currency);
            // biz_id 取账户ID：同一账户只能导入一次，重复导入被 uk_biz 拦截，天然幂等
            CrmSupplierFundChangeCmd cmd = CrmSupplierFundChangeCmd.of(item.getSupplierId(), currency,
                    SupplierFundBizTypeEnum.INIT.getCode(), account.getId(), amount);
            cmd.setAccountId(account.getId());
            cmd.setBizNo("期初余额 " + currency);
            cmd.setRemark(StringUtils.isNotEmpty(item.getRemark()) ? item.getRemark() : "上线期初余额导入");
            try
            {
                crmSupplierFundLedger.change(cmd);
            }
            catch (ServiceException e)
            {
                throw new ServiceException("渠道[" + supplier.getName() + "]期初导入失败：" + e.getMessage());
            }
            success++;
        }
        return success;
    }

    @Override
    public List<CrmSupplierFundCheckVo> checkConsistency()
    {
        List<CrmSupplierFundAccount> accounts = crmSupplierFundAccountMapper.selectAllAccounts();
        List<CrmSupplierFundCheckVo> mismatches = new ArrayList<>();
        for (CrmSupplierFundAccount account : accounts)
        {
            BigDecimal balance = nvl(account.getBalance());
            BigDecimal flowSum = crmSupplierFundFlowMapper.sumSignedAmount(account.getId());
            if (flowSum == null)
            {
                flowSum = BigDecimal.ZERO;
            }
            if (balance.compareTo(flowSum) == 0)
            {
                continue;
            }
            CrmSupplierFundCheckVo item = new CrmSupplierFundCheckVo();
            item.setAccountId(account.getId());
            item.setSupplierId(account.getSupplierId());
            item.setCurrency(account.getCurrency());
            CrmSupplier supplier = crmSupplierMapper.selectCrmSupplierById(account.getSupplierId());
            item.setSupplierName(supplier == null ? "-" : supplier.getName());
            item.setBalance(balance);
            item.setFlowSum(flowSum);
            item.setDiff(balance.subtract(flowSum));
            mismatches.add(item);
        }
        return mismatches;
    }

    @Override
    public int countPendingRecharge()
    {
        return crmSupplierRechargeMapper.countPending(crmSupplierFundDataScope.scopeOwnerUser());
    }

    /**
     * 校验渠道存在且未删除
     *
     * @param supplierId 渠道ID
     * @return 渠道
     */
    private CrmSupplier requireSupplier(Long supplierId)
    {
        CrmSupplier supplier = crmSupplierMapper.selectCrmSupplierById(supplierId);
        if (supplier == null)
        {
            throw new ServiceException("渠道不存在");
        }
        if (supplier.getDeleted() != null && supplier.getDeleted() == 1)
        {
            throw new ServiceException("渠道已删除，不能进行资金操作");
        }
        return supplier;
    }

    /**
     * 本月起始时间（汇总卡片口径）
     *
     * @return 本月 1 日 00:00:00
     */
    private Date monthStart()
    {
        Calendar calendar = Calendar.getInstance();
        calendar.set(Calendar.DAY_OF_MONTH, 1);
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        return calendar.getTime();
    }

    /**
     * 空值归零
     *
     * @param value 金额
     * @return 非空金额
     */
    private BigDecimal nvl(BigDecimal value)
    {
        return value == null ? BigDecimal.ZERO : value;
    }

    /**
     * 当前登录用户ID
     *
     * @return 用户ID
     */
    private Long currentUserId()
    {
        try
        {
            Long userId = SecurityUtils.getUserId();
            return userId == null ? 1L : userId;
        }
        catch (Exception e)
        {
            return 1L;
        }
    }

    /**
     * 付款方式名称
     *
     * @param payType 编码
     * @return 名称
     */
    private String payTypeName(Integer payType)
    {
        if (payType == null)
        {
            return "-";
        }
        switch (payType)
        {
            case 1:
                return "对公转账";
            case 2:
                return "平台余额划转";
            case 3:
                return "其他";
            default:
                return "-";
        }
    }

    /**
     * 付款单状态名称
     *
     * @param status 编码
     * @return 名称
     */
    private String rechargeStatusName(Integer status)
    {
        if (status == null)
        {
            return "-";
        }
        switch (status)
        {
            case RECHARGE_PENDING:
                return "待审核";
            case RECHARGE_POSTED:
                return "已入账";
            case STATUS_REJECTED:
                return "已驳回";
            default:
                return "-";
        }
    }

    /**
     * 退回单状态名称
     *
     * @param status 编码
     * @return 名称
     */
    private String refundStatusName(Integer status)
    {
        if (status == null)
        {
            return "-";
        }
        switch (status)
        {
            case REFUND_PENDING:
                return "待审批";
            case REFUND_DONE:
                return "已退回";
            case STATUS_REJECTED:
                return "已驳回";
            default:
                return "-";
        }
    }
}
