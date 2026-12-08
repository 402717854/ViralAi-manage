package com.ruoyi.crm.service.support;

import java.math.BigDecimal;
import java.util.Date;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.crm.domain.CrmSupplierFundAccount;
import com.ruoyi.crm.domain.CrmSupplierFundFlow;
import com.ruoyi.crm.dto.CrmSupplierFundChangeCmd;
import com.ruoyi.crm.enums.CrmCurrencyEnum;
import com.ruoyi.crm.enums.SupplierFundBizTypeEnum;
import com.ruoyi.crm.mapper.CrmSupplierFundAccountMapper;
import com.ruoyi.crm.mapper.CrmSupplierFundFlowMapper;

/**
 * 渠道资金账本
 *
 * <p><b>所有</b>渠道账户余额变动都必须走 {@link #change(CrmSupplierFundChangeCmd)}，
 * 由本类统一完成「锁账户 → 校验余额 → 写流水 → 更新余额」。
 * 禁止任何业务代码直接 update 余额：绕过账本必然导致流水与余额不一致，
 * 而账实一致是这套系统唯一不能妥协的指标。</p>
 *
 * <p>与客户资金账本 {@link CrmCustomerFundLedger} 结构对称但独立实现：
 * 客户侧已上线且与账单结算链路紧耦合，为渠道需求去改动它只会引入回归风险。
 * 两者共享的设计约束（只增不改、方向由类型决定、行锁 + 版本号兜底、uk_biz 幂等）
 * 在此逐条复刻，任何一侧的规则变更都必须同步另一侧。</p>
 *
 * <p>渠道币种单一，账户按 {@code (supplierId, currency)} 定位；撤销类操作传入
 * {@code accountId} 走原路退回，避免账户结构变化后退错账户。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Component
public class CrmSupplierFundLedger
{
    /** 无登录上下文（定时任务）时的操作人 */
    private static final Long SYSTEM_USER_ID = 1L;

    @Autowired
    private CrmSupplierFundAccountMapper crmSupplierFundAccountMapper;

    @Autowired
    private CrmSupplierFundFlowMapper crmSupplierFundFlowMapper;

    @Autowired
    private CrmSupplierFundNoGenerator crmSupplierFundNoGenerator;

    /**
     * 查询指定币种账户的可用余额（账户不存在视为 0）
     *
     * @param supplierId 渠道ID
     * @param currency 币种，空值按人民币
     * @return 可用余额
     */
    public BigDecimal availableBalance(Long supplierId, String currency)
    {
        if (supplierId == null)
        {
            return BigDecimal.ZERO;
        }
        String normalized = CrmCurrencyEnum.normalize(currency);
        CrmSupplierFundAccount account = crmSupplierFundAccountMapper.selectBySupplierId(supplierId, normalized);
        return account == null ? BigDecimal.ZERO : account.available();
    }

    /**
     * 校验指定币种账户余额是否充足
     *
     * @param supplierId 渠道ID
     * @param currency 币种
     * @param amount 需要的金额
     */
    public void assertSufficient(Long supplierId, String currency, BigDecimal amount)
    {
        BigDecimal available = availableBalance(supplierId, currency);
        if (available.compareTo(amount) < 0)
        {
            throw new ServiceException(String.format("%s账户可用余额不足：可用 %s，本次需扣减 %s",
                    CrmCurrencyEnum.infoOf(currency), available.toPlainString(), amount.toPlainString()));
        }
    }

    /**
     * 确保账户存在（首次付款 / 首次调账时按需开户）
     *
     * <p>不预建空账户：空账户会让财务误以为该渠道账户已经启用。</p>
     *
     * @param supplierId 渠道ID
     * @param currency 币种
     * @return 账户
     */
    public CrmSupplierFundAccount ensureAccount(Long supplierId, String currency)
    {
        String normalized = CrmCurrencyEnum.normalize(currency);
        CrmSupplierFundAccount account = crmSupplierFundAccountMapper.selectBySupplierId(supplierId, normalized);
        if (account != null)
        {
            return account;
        }
        CrmSupplierFundAccount created = new CrmSupplierFundAccount();
        created.setSupplierId(supplierId);
        created.setCurrency(normalized);
        created.setBalance(BigDecimal.ZERO);
        created.setFrozenAmount(BigDecimal.ZERO);
        created.setTotalRecharge(BigDecimal.ZERO);
        created.setTotalDeduct(BigDecimal.ZERO);
        created.setTotalRefund(BigDecimal.ZERO);
        created.setStatus(1);
        created.setLastFlowTime(new Date());
        try
        {
            crmSupplierFundAccountMapper.insertAccount(created);
            return created;
        }
        catch (DuplicateKeyException e)
        {
            // 并发开户：唯一键 uk_supplier_currency 兜底，回查即可
            return crmSupplierFundAccountMapper.selectBySupplierId(supplierId, normalized);
        }
    }

    /**
     * 锁定账户（不存在则先开户再锁）
     *
     * @param supplierId 渠道ID
     * @param currency 币种
     * @return 已加行锁的账户
     */
    private CrmSupplierFundAccount lockAccount(Long supplierId, String currency)
    {
        String normalized = CrmCurrencyEnum.normalize(currency);
        CrmSupplierFundAccount account = crmSupplierFundAccountMapper.selectBySupplierIdForUpdate(supplierId, normalized);
        if (account == null)
        {
            ensureAccount(supplierId, normalized);
            account = crmSupplierFundAccountMapper.selectBySupplierIdForUpdate(supplierId, normalized);
        }
        if (account == null)
        {
            throw new ServiceException("渠道资金账户初始化失败，请重试");
        }
        return account;
    }

    /**
     * 按账户ID锁定（撤销类操作原路退回）
     *
     * @param accountId 账户ID
     * @return 已加行锁的账户
     */
    private CrmSupplierFundAccount lockAccountById(Long accountId)
    {
        CrmSupplierFundAccount account = crmSupplierFundAccountMapper.selectByIdForUpdate(accountId);
        if (account == null)
        {
            throw new ServiceException("原资金账户不存在，无法原路退回，请人工核对账目");
        }
        return account;
    }

    /**
     * 执行一次资金变动
     *
     * @param cmd 变动指令
     * @return 生成的流水
     */
    @Transactional(rollbackFor = Exception.class)
    public CrmSupplierFundFlow change(CrmSupplierFundChangeCmd cmd)
    {
        if (cmd == null || cmd.getSupplierId() == null)
        {
            throw new ServiceException("渠道ID不能为空");
        }
        SupplierFundBizTypeEnum bizType = SupplierFundBizTypeEnum.getByCode(cmd.getBizType());
        if (bizType == null)
        {
            throw new ServiceException("资金变动类型不合法");
        }
        BigDecimal amount = cmd.getAmount();
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0)
        {
            throw new ServiceException("资金变动金额必须大于 0");
        }
        if (cmd.getBizId() == null)
        {
            throw new ServiceException("业务单据ID不能为空");
        }
        String currency = CrmCurrencyEnum.normalize(cmd.getCurrency());

        // 指定 accountId 时按账户锁定（撤销退回），否则按渠道 + 币种定位
        CrmSupplierFundAccount account = cmd.getAccountId() == null
                ? lockAccount(cmd.getSupplierId(), currency)
                : lockAccountById(cmd.getAccountId());
        if (account.getStatus() != null && account.getStatus() == 0)
        {
            throw new ServiceException("渠道" + CrmCurrencyEnum.infoOf(account.getCurrency()) + "账户已冻结，不能发生资金变动");
        }

        // 幂等预检：数据库唯一键 uk_biz 是最终保证，这里只是为了给出可读提示
        CrmSupplierFundFlow exists = crmSupplierFundFlowMapper
                .selectByBiz(bizType.getCode(), cmd.getBizId());
        if (exists != null)
        {
            throw new ServiceException("该单据已产生资金流水（" + exists.getFlowNo() + "），请勿重复操作");
        }

        BigDecimal before = nvl(account.getBalance());
        BigDecimal after = bizType.isIncome() ? before.add(amount) : before.subtract(amount);
        if (!bizType.isIncome() && after.compareTo(BigDecimal.ZERO) < 0)
        {
            throw new ServiceException(String.format("%s账户可用余额不足：当前余额 %s，本次需扣减 %s",
                    CrmCurrencyEnum.infoOf(account.getCurrency()), before.toPlainString(), amount.toPlainString()));
        }

        CrmSupplierFundFlow flow = new CrmSupplierFundFlow();
        flow.setFlowNo(crmSupplierFundNoGenerator.generateFlowNo());
        flow.setAccountId(account.getId());
        flow.setSupplierId(account.getSupplierId());
        // 流水币种一律取账户币种，保证与账户天然一致，避免调用方传错
        flow.setCurrency(account.getCurrency());
        flow.setBizType(bizType.getCode());
        flow.setBizId(cmd.getBizId());
        flow.setBizNo(cmd.getBizNo());
        flow.setDirection(bizType.getDirection());
        flow.setAmount(amount);
        flow.setBalanceBefore(before);
        flow.setBalanceAfter(after);
        flow.setSettleId(cmd.getSettleId());
        flow.setSettleNo(cmd.getSettleNo());
        flow.setBillCycle(cmd.getBillCycle());
        flow.setRemark(cmd.getRemark());
        flow.setOperator(cmd.getOperator() == null ? currentUserId() : cmd.getOperator());
        try
        {
            crmSupplierFundFlowMapper.insertFlow(flow);
        }
        catch (DuplicateKeyException e)
        {
            throw new ServiceException("该单据已产生资金流水，请勿重复操作");
        }

        BigDecimal totalRecharge = nvl(account.getTotalRecharge());
        BigDecimal totalDeduct = nvl(account.getTotalDeduct());
        BigDecimal totalRefund = nvl(account.getTotalRefund());
        switch (bizType)
        {
            case RECHARGE:
                totalRecharge = totalRecharge.add(amount);
                break;
            case DEDUCT:
                totalDeduct = totalDeduct.add(amount);
                break;
            case REFUND:
                totalRefund = totalRefund.add(amount);
                break;
            case REVERSE:
            case DEDUCT_CANCEL:
                // 冲销退回 / 撤销成本扣减：冲减累计扣减，不重复计入付款
                totalDeduct = totalDeduct.subtract(amount);
                break;
            case REVERSE_CANCEL:
                // 撤销「冲销退回」：把退掉的钱重新计入扣减
                totalDeduct = totalDeduct.add(amount);
                break;
            default:
                // 人工调账、期初余额不进入三个累计口径
                break;
        }

        int rows = crmSupplierFundAccountMapper.updateAccountBalance(account.getId(), after,
                totalRecharge, totalDeduct, totalRefund, new Date(), account.getVersion());
        if (rows == 0)
        {
            throw new ServiceException("账户余额更新冲突，请重试");
        }
        return flow;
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
     * 当前操作人，无登录上下文回退系统账号
     *
     * @return 用户ID
     */
    private Long currentUserId()
    {
        try
        {
            Long userId = SecurityUtils.getUserId();
            return userId == null ? SYSTEM_USER_ID : userId;
        }
        catch (Exception e)
        {
            return SYSTEM_USER_ID;
        }
    }
}
