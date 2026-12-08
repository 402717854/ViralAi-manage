package com.ruoyi.crm.mapper;

import java.util.Date;
import java.util.List;

import org.apache.ibatis.annotations.Param;

import com.ruoyi.crm.domain.CrmSupplierRefund;
import com.ruoyi.crm.dto.CrmSupplierRefundDto;

/**
 * 渠道退回单Mapper接口
 *
 * @author ruoyi
 * @date 2026-12-08
 */
public interface CrmSupplierRefundMapper
{
    /**
     * 新增退回单
     *
     * @param refund 退回单
     * @return 结果
     */
    public int insertRefund(CrmSupplierRefund refund);

    /**
     * 退回单分页
     *
     * @param query 查询条件
     * @return 列表
     */
    public List<CrmSupplierRefundDto> selectRefundList(CrmSupplierRefundDto query);

    /**
     * 按ID查询实体
     *
     * @param id 主键
     * @return 退回单
     */
    public CrmSupplierRefund selectById(Long id);

    /**
     * 按ID查询并加行锁
     *
     * @param id 主键
     * @return 退回单
     */
    public CrmSupplierRefund selectByIdForUpdate(Long id);

    /**
     * 更新审批状态：仅当当前状态为 expectedStatus 时才更新
     *
     * @param id 主键
     * @param expectedStatus 期望的当前状态
     * @param status 目标状态
     * @param auditor 审批人
     * @param auditTime 审批时间
     * @param auditRemark 审批意见
     * @return 影响行数
     */
    public int updateStatus(@Param("id") Long id,
                            @Param("expectedStatus") Integer expectedStatus,
                            @Param("status") Integer status,
                            @Param("auditor") Long auditor,
                            @Param("auditTime") Date auditTime,
                            @Param("auditRemark") String auditRemark);
}
