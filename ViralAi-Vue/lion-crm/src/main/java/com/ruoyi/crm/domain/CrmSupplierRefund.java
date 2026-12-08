package com.ruoyi.crm.domain;

import java.math.BigDecimal;
import java.util.Date;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.ruoyi.common.core.domain.BaseEntity;

import lombok.Getter;
import lombok.Setter;

/**
 * 渠道退回单对象 crm_supplier_refund
 *
 * <p>对应客户侧的「退款单」，但收款方相反：客户退款是平台把钱退给客户，
 * 渠道退回是渠道把预付款退回平台。因此登记的是「我方收款户名/账号/开户行」。</p>
 *
 * <p>审批通过即扣减渠道账户余额并写退回流水；已退回不可撤销。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Getter
@Setter
public class CrmSupplierRefund extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 主键 */
    private Long id;

    /** 退回单号 SRF-yyyyMMdd-000001 */
    private String refundNo;

    /** 渠道ID */
    private Long supplierId;

    /** 币种 CNY/USD，必须与扣款账户币种一致 */
    private String currency;

    /** 退回金额 */
    private BigDecimal amount;

    /** 退回方式：1原路退回 2其他方式 */
    private Integer refundType;

    /** 我方收款户名 */
    private String receiveName;

    /** 我方收款账号 */
    private String receiveAccount;

    /** 我方开户行 */
    private String receiveBank;

    /** 到账凭证号 */
    private String voucherNo;

    /** 退回原因 */
    private String reason;

    /** 状态：0待审批 1已退回 2已驳回 */
    private Integer status;

    /** 审批人 */
    private Long auditor;

    /** 审批时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date auditTime;

    /** 审批意见 */
    private String auditRemark;

    /** 申请人 */
    private Long creator;
}
