package com.ruoyi.crm.dto;

import lombok.Getter;
import lombok.Setter;

/**
 * 渠道资金下拉选项对象
 *
 * <p>付款登记弹窗的渠道选择器数据源：只返回启用且未删除的渠道，
 * 并带上渠道币种，供前端只读展示「记账币种」。</p>
 *
 * <p>不复用 {@code CrmSupplierOptionDto}：后者只暴露 id/name，不带币种，
 * 而渠道付款必须知道币种才能给出正确的金额提示与符号。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Getter
@Setter
public class CrmSupplierFundOptionDto
{
    /** 渠道ID */
    private Long id;

    /** 渠道名称 */
    private String name;

    /** 渠道编码 */
    private String supplierCode;

    /** 渠道计费币种 CNY/USD */
    private String currency;

    /** 渠道状态：1启用 0停用 */
    private Integer status;
}
