package com.ruoyi.crm.dto;

import java.math.BigDecimal;

import lombok.Getter;
import lombok.Setter;

/**
 * 渠道退回申请请求对象
 *
 * <p>收款方是平台自己，故登记「我方收款户名/账号/开户行」。
 * 币种由渠道决定，不接受前端传值。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Getter
@Setter
public class CrmSupplierFundRefundVo
{
    /** 渠道ID */
    private Long supplierId;

    /** 退回金额，必须大于 0 且不超过可用余额 */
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

    /** 退回原因，必填 */
    private String reason;
}
