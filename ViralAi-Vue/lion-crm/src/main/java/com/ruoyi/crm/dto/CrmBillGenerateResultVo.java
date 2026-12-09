package com.ruoyi.crm.dto;

import java.math.BigDecimal;
import java.util.List;

import lombok.Getter;
import lombok.Setter;

/**
 * 账单生成结果
 *
 * @author ruoyi
 * @date 2026-11-04
 */
@Getter
@Setter
public class CrmBillGenerateResultVo
{
    /** 账期 */
    private String billCycle;

    /** 渠道ID */
    private Long supplierId;

    /** 渠道计费币种，本批账单的币种（同一渠道只会有一个币种） */
    private String currency;

    /** 因合同/渠道币种不一致而跳过的合同数（不生成金额存疑的账单） */
    private Integer currencyMismatchCount;

    /** 跳过说明，逐条列出被跳过的合同与原因，供前端提示人工处理 */
    private List<String> warnings;

    /** 新生成账单数 */
    private Integer billCount;

    /** 归集用量条数 */
    private Integer usageCount;

    /** 应收合计 */
    private BigDecimal totalSellAmount;

    /** 原始消耗合计 = Σ 本批账单的 total_original_fees，便于生成后即时核对折扣执行情况 */
    private BigDecimal totalOriginalFees;

    /** 成本合计 */
    private BigDecimal totalCostAmount;

    /** 毛利合计 */
    private BigDecimal totalGrossProfit;

    /** 因已存在账单而跳过的合同数 */
    private Integer skippedCount;

    /** 新生成账单列表 */
    private List<CrmContractBillDto> bills;
}
