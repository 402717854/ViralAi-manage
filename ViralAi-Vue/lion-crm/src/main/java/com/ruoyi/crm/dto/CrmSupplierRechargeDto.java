package com.ruoyi.crm.dto;

import java.math.BigDecimal;
import java.util.Date;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.ruoyi.common.core.domain.BaseEntity;

import lombok.Getter;
import lombok.Setter;

/**
 * 渠道付款单传输对象
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Getter
@Setter
public class CrmSupplierRechargeDto extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 主键 */
    private Long id;

    /** 付款单号 */
    private String rechargeNo;

    /** 渠道ID */
    private Long supplierId;

    /** 渠道名称 */
    private String supplierName;

    /** 渠道编码 */
    private String supplierCode;

    /** 币种 CNY/USD */
    private String currency;

    /** 付款金额 */
    private BigDecimal amount;

    /** 付款方式 */
    private Integer payType;

    /** 付款方式名称 */
    private String payTypeName;

    /** 我方付款账户 */
    private String payAccount;

    /** 渠道收款户名 */
    private String receiverName;

    /** 渠道收款账号 */
    private String receiverAccount;

    /** 付款时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date payTime;

    /** 银行流水号 */
    private String bankSerialNo;

    /** 凭证地址 */
    private String voucherUrl;

    /** 状态：0待审核 1已入账 2已驳回 */
    private Integer status;

    /** 状态名称 */
    private String statusName;

    /** 审核人 */
    private Long auditor;

    /** 审核人姓名 */
    private String auditorName;

    /** 审核时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date auditTime;

    /** 审核意见 */
    private String auditRemark;

    /** 登记人 */
    private Long creator;

    /** 登记人姓名 */
    private String creatorName;
}
