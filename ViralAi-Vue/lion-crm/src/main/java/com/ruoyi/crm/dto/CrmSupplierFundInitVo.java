package com.ruoyi.crm.dto;

import java.math.BigDecimal;
import java.util.List;

import lombok.Getter;
import lombok.Setter;

/**
 * 渠道期初余额批量导入请求对象
 *
 * <p>上线切换专用：按渠道实际预付款余额录入，导入后账户余额即为真实余额，
 * 从此账实对齐。同一渠道重复导入会被流水唯一键拦截。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Getter
@Setter
public class CrmSupplierFundInitVo
{
    /** 导入明细 */
    private List<Item> items;

    /**
     * 导入明细行
     */
    @Getter
    @Setter
    public static class Item
    {
        /** 渠道ID */
        private Long supplierId;

        /** 期初余额，必须 >= 0 */
        private BigDecimal amount;

        /** 备注 */
        private String remark;
    }
}
