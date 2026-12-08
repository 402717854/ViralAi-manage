package com.ruoyi.crm.dto;

import java.math.BigDecimal;

import lombok.Getter;
import lombok.Setter;

/**
 * 渠道人工调账请求对象
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Getter
@Setter
public class CrmSupplierFundAdjustVo
{
    /** 渠道ID */
    private Long supplierId;

    /** 调账金额，恒为正数，方向由 direction 决定 */
    private BigDecimal amount;

    /** 方向：1调增 2调减 */
    private Integer direction;

    /** 调账原因，必填 */
    private String reason;

    /** 凭证附件地址 */
    private String voucherUrl;
}
