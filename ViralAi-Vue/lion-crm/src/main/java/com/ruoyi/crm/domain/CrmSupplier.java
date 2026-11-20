package com.ruoyi.crm.domain;

import lombok.Getter;
import lombok.Setter;
import com.ruoyi.common.core.domain.BaseEntity;

/**
 * CRM 供应商对象 crm_supplier
 * 
 * @author ruoyi
 * @date 2026-10-27
 */
@Getter
@Setter
public class CrmSupplier extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 编号，主键自增 */
    private Long id;

    /** 渠道编码，用于合同编号前缀，如 QD001 */
    private String supplierCode;

    /** 供应商名称 */
    private String name;

    /** 渠道类型：1 自营，2 三方 */
    private Integer supplierType;

    /** 计费币种 CNY/USD：决定该渠道能签什么币种的合同，是合同币种的约束来源 */
    private String currency;

    /** 负责人 */
    private String ownerUser;

    /** 状态 */
    private Integer status;

    /** 手机 */
    private String mobile;

    /** 邮箱 */
    private String email;

    /** 详细地址 */
    private String detailAddress;

    /** 结算方式 */
    private Long payType;

    /** 创建者 */
    private Long creator;

    /** 更新者 */
    private Long updater;

    /** 是否删除 */
    private Integer deleted;

}
