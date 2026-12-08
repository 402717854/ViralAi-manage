package com.ruoyi.crm.dto;

import java.math.BigDecimal;
import java.util.Date;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.ruoyi.common.core.domain.BaseEntity;

import lombok.Getter;
import lombok.Setter;

/**
 * 渠道退回单传输对象
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Getter
@Setter
public class CrmSupplierRefundDto extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 主键 */
    private Long id;

    /** 退回单号 */
    private String refundNo;

    /** 渠道ID */
    private Long supplierId;

    /** 渠道名称 */
    private String supplierName;

    /** 渠道编码 */
    private String supplierCode;

    /** 币种 CNY/USD */
    private String currency;

    /** 退回金额 */
    private BigDecimal amount;

    /** 退回方式 */
    private Integer refundType;

    /** 退回方式名称 */
    private String refundTypeName;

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

    /** 状态名称 */
    private String statusName;

    /** 审批人 */
    private Long auditor;

    /** 审批人姓名 */
    private String auditorName;

    /** 审批时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date auditTime;

    /** 审批意见 */
    private String auditRemark;

    /** 申请人 */
    private Long creator;

    /** 申请人姓名 */
    private String creatorName;
}
