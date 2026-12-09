package com.ruoyi.crm.dto;

import java.math.BigDecimal;

import lombok.Getter;
import lombok.Setter;

/**
 * 账单分组汇总（按合同聚合的用量结果，仅服务内部使用）
 *
 * @author ruoyi
 * @date 2026-11-04
 */
@Getter
@Setter
public class CrmBillGroupDto
{
    /** 合同ID */
    private Long contractId;

    /** 客户ID */
    private Long customerId;

    /** 渠道ID */
    private Long supplierId;

    /** 合同币种 CNY/USD（用于生成前与渠道币种做一致性校验） */
    private String currency;

    /** 总token */
    private Long totalTokens;

    /** 原始消耗总额 = Σ usage.total_fees（折扣前），承接 selectBillGroups 的汇总结果 */
    private BigDecimal totalOriginalFees;

    /** 应收总额 */
    private BigDecimal totalSellAmount;

    /** 成本总额 */
    private BigDecimal totalCostAmount;

    /** 毛利总额 */
    private BigDecimal totalGrossProfit;

    /** 用量条数 */
    private Integer usageCount;
}
