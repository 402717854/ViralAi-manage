package com.ruoyi.crm.domain;

import java.math.BigDecimal;
import java.util.Date;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.ruoyi.common.core.domain.BaseEntity;

import lombok.Getter;
import lombok.Setter;

/**
 * 渠道资金账户对象 crm_supplier_fund_account
 *
 * <p>记录平台在某个渠道（{@code crm_supplier}）的预付款余额，是成本侧的资金载体，
 * 与客户资金账户（{@code crm_customer_account}）结构对称、语义相反：
 * 客户账户是「预收」（负债），渠道账户是「预付」（资产）。</p>
 *
 * <p>账户币种恒等于 {@code crm_supplier.currency}（渠道计费币种是唯一事实来源），
 * 因此正常情况一个渠道只有一行；唯一键仍按 {@code (supplier_id, currency)} 建，
 * 为未来多币种渠道留余地。</p>
 *
 * <p>注意与 {@code crm_supplier_account} 区分：后者是渠道的 API 密钥账户
 * （account_name / api_key / type），与资金无关。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Getter
@Setter
public class CrmSupplierFundAccount extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 主键 */
    private Long id;

    /** 渠道ID */
    private Long supplierId;

    /** 账户币种 CNY/USD，与渠道ID共同构成账户唯一键 */
    private String currency;

    /** 账面余额（平台在该渠道的预付款） */
    private BigDecimal balance;

    /** 冻结金额（当前未启用） */
    private BigDecimal frozenAmount;

    /** 累计付款 */
    private BigDecimal totalRecharge;

    /** 累计成本扣减 */
    private BigDecimal totalDeduct;

    /** 累计退回 */
    private BigDecimal totalRefund;

    /** 乐观锁版本号 */
    private Integer version;

    /** 状态：1正常 0冻结 */
    private Integer status;

    /** 最近一次资金变动时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date lastFlowTime;

    /**
     * 可用余额 = 账面余额 - 冻结金额
     *
     * @return 可用余额
     */
    public BigDecimal available()
    {
        BigDecimal total = balance == null ? BigDecimal.ZERO : balance;
        BigDecimal frozen = frozenAmount == null ? BigDecimal.ZERO : frozenAmount;
        return total.subtract(frozen);
    }
}
