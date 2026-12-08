package com.ruoyi.crm.mapper;

import com.ruoyi.crm.domain.CrmSupplierFundAdjust;

/**
 * 渠道资金人工调账Mapper接口
 *
 * @author ruoyi
 * @date 2026-12-08
 */
public interface CrmSupplierFundAdjustMapper
{
    /**
     * 新增调账单
     *
     * @param adjust 调账单
     * @return 结果
     */
    public int insertAdjust(CrmSupplierFundAdjust adjust);

    /**
     * 按ID查询调账单
     *
     * @param id 主键
     * @return 调账单
     */
    public CrmSupplierFundAdjust selectById(Long id);
}
