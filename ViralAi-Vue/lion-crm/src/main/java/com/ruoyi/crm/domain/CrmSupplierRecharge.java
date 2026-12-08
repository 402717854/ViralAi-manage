package com.ruoyi.crm.domain;

import java.math.BigDecimal;
import java.util.Date;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.ruoyi.common.core.domain.BaseEntity;

import lombok.Getter;
import lombok.Setter;

/**
 * 渠道付款单对象 crm_supplier_recharge
 *
 * <p>对应客户侧的「充值单」，但资金方向相反：客户充值单是客户把钱付给平台，
 * 渠道付款单是平台把钱付给渠道。因此登记的账户信息是
 * 「我方付款账户 + 渠道收款户名/账号」，而不是客户侧的「付款方名称」。</p>
 *
 * <p>已入账的付款单不可编辑、不可删除，纠错只能走人工调账或退回。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Getter
@Setter
public class CrmSupplierRecharge extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 主键 */
    private Long id;

    /** 付款单号 SRC-yyyyMMdd-000001 */
    private String rechargeNo;

    /** 渠道ID */
    private Long supplierId;

    /** 币种 CNY/USD，决定入账到哪个账户（快照等于渠道币种） */
    private String currency;

    /** 付款金额 */
    private BigDecimal amount;

    /** 付款方式：1对公转账 2平台余额划转 3其他 */
    private Integer payType;

    /** 我方付款账户（户名） */
    private String payAccount;

    /** 渠道收款户名 */
    private String receiverName;

    /** 渠道收款账号（建议只存后四位） */
    private String receiverAccount;

    /** 付款时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date payTime;

    /** 银行流水号，同一渠道下唯一 */
    private String bankSerialNo;

    /** 凭证附件地址 */
    private String voucherUrl;

    /** 状态：0待审核 1已入账 2已驳回 */
    private Integer status;

    /** 审核人 */
    private Long auditor;

    /** 审核时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date auditTime;

    /** 审核意见 */
    private String auditRemark;

    /** 登记人 */
    private Long creator;
}
