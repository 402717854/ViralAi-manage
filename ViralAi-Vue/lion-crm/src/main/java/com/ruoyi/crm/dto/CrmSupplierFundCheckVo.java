package com.ruoyi.crm.dto;

import java.math.BigDecimal;

import lombok.Getter;
import lombok.Setter;

/**
 * 渠道资金账实校验结果
 *
 * <p>校验口径：账户余额 应等于 Σ流水（入账 - 出账）。不一致只报告、不自动修正，
 * 自动修正会掩盖问题。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Getter
@Setter
public class CrmSupplierFundCheckVo
{
    /** 账户ID */
    private Long accountId;

    /** 渠道ID */
    private Long supplierId;

    /** 渠道名称 */
    private String supplierName;

    /** 账户币种 CNY/USD */
    private String currency;

    /** 账户余额 */
    private BigDecimal balance;

    /** 流水汇总（入账 - 出账） */
    private BigDecimal flowSum;

    /** 差额 = 余额 - 流水汇总 */
    private BigDecimal diff;
}
