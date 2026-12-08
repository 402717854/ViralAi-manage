package com.ruoyi.crm.dto;

import java.math.BigDecimal;

import lombok.Getter;
import lombok.Setter;

/**
 * 渠道资金汇总对象（渠道账户页签顶部汇总条）
 *
 * <p>按币种独立统计：人民币与美元各自汇总，<b>绝不跨币种相加</b>。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Getter
@Setter
public class CrmSupplierFundSummaryVo
{
    /** 统计币种 CNY/USD */
    private String currency;

    /** 渠道数（已开户渠道） */
    private Integer supplierCount;

    /** 预付款余额合计 */
    private BigDecimal totalBalance;

    /** 本月付款合计 */
    private BigDecimal monthRecharge;

    /** 本月成本扣减合计 */
    private BigDecimal monthDeduct;

    /** 本月退回合计 */
    private BigDecimal monthRefund;

    /** 待审核付款单数 */
    private Integer pendingRechargeCount;
}
