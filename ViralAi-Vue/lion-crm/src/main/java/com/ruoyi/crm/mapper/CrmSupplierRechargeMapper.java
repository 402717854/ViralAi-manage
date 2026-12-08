package com.ruoyi.crm.mapper;

import java.util.Date;
import java.util.List;

import org.apache.ibatis.annotations.Param;

import com.ruoyi.crm.domain.CrmSupplierRecharge;
import com.ruoyi.crm.dto.CrmSupplierRechargeDto;

/**
 * 渠道付款单Mapper接口
 *
 * @author ruoyi
 * @date 2026-12-08
 */
public interface CrmSupplierRechargeMapper
{
    /**
     * 新增付款单
     *
     * @param recharge 付款单
     * @return 结果
     */
    public int insertRecharge(CrmSupplierRecharge recharge);

    /**
     * 付款单分页
     *
     * @param query 查询条件
     * @return 列表
     */
    public List<CrmSupplierRechargeDto> selectRechargeList(CrmSupplierRechargeDto query);

    /**
     * 按ID查询实体
     *
     * @param id 主键
     * @return 付款单
     */
    public CrmSupplierRecharge selectById(Long id);

    /**
     * 按ID查询并加行锁（审核时防并发重复入账）
     *
     * @param id 主键
     * @return 付款单
     */
    public CrmSupplierRecharge selectByIdForUpdate(Long id);

    /**
     * 更新审核状态：仅当当前状态为 expectedStatus 时才更新，天然防重复审核
     *
     * @param id 主键
     * @param expectedStatus 期望的当前状态
     * @param status 目标状态
     * @param auditor 审核人
     * @param auditTime 审核时间
     * @param auditRemark 审核意见
     * @return 影响行数，0 表示状态已变更
     */
    public int updateStatus(@Param("id") Long id,
                            @Param("expectedStatus") Integer expectedStatus,
                            @Param("status") Integer status,
                            @Param("auditor") Long auditor,
                            @Param("auditTime") Date auditTime,
                            @Param("auditRemark") String auditRemark);

    /**
     * 统计待审核付款单数
     *
     * @param ownerUser 数据权限负责人，为空不限
     * @return 条数
     */
    public int countPending(@Param("ownerUser") String ownerUser);
}
