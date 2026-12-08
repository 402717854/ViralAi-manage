package com.ruoyi.crm.dto;

import java.math.BigDecimal;
import java.util.Date;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.ruoyi.common.core.domain.BaseEntity;

import lombok.Getter;
import lombok.Setter;

/**
 * 渠道资金流水传输对象
 *
 * <p>查询入参：supplierId / bizType / direction / flowNo / params.beginTime / params.endTime。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Getter
@Setter
public class CrmSupplierFundFlowDto extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 主键 */
    private Long id;

    /** 流水号 */
    private String flowNo;

    /** 账户ID */
    private Long accountId;

    /** 渠道ID */
    private Long supplierId;

    /** 渠道名称 */
    private String supplierName;

    /** 币种 CNY/USD */
    private String currency;

    /** 业务类型 */
    private Integer bizType;

    /** 业务类型名称 */
    private String bizTypeName;

    /** 业务单据ID */
    private Long bizId;

    /** 业务单据编号 */
    private String bizNo;

    /** 方向：1入账 2出账 */
    private Integer direction;

    /** 变动金额（恒为正） */
    private BigDecimal amount;

    /** 变动前余额 */
    private BigDecimal balanceBefore;

    /** 变动后余额 */
    private BigDecimal balanceAfter;

    /** 关联成本结算单ID */
    private Long settleId;

    /** 关联成本结算单号 */
    private String settleNo;

    /** 关联账期 yyyy-MM */
    private String billCycle;

    /** 操作人 */
    private Long operator;

    /** 操作人姓名 */
    private String operatorName;

    /**
     * 流水生成时间（对应 create_time）
     *
     * <p>单独取别名 flow_time：BaseEntity 已有 createTime，直接同名映射会被父类字段遮蔽，
     * 前端拿不到值。</p>
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date flowTime;
}
