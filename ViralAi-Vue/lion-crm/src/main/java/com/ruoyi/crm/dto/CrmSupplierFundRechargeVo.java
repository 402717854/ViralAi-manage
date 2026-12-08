package com.ruoyi.crm.dto;

import java.math.BigDecimal;
import java.util.Date;

import com.fasterxml.jackson.annotation.JsonFormat;

import lombok.Getter;
import lombok.Setter;

/**
 * 渠道付款登记请求对象
 *
 * <p>不含币种字段：渠道付款的记账币种恒等于 {@code crm_supplier.currency}，
 * 由后端读取，不接受前端传值覆盖，避免出现「CNY 渠道记成 USD 付款」。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Getter
@Setter
public class CrmSupplierFundRechargeVo
{
    /** 渠道ID */
    private Long supplierId;

    /** 付款金额，必须大于 0 */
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

    /** 备注 */
    private String remark;
}
