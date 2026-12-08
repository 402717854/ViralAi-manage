package com.ruoyi.crm.dto;

import java.math.BigDecimal;
import java.util.Date;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.ruoyi.common.core.domain.BaseEntity;

import lombok.Getter;
import lombok.Setter;

/**
 * 渠道资金账户传输对象
 *
 * <p>列表以渠道（{@code crm_supplier}）为主表左连账户，未开户渠道也会出现一行（余额 0），
 * 保证「渠道全量可见」，避免财务误以为漏了渠道。</p>
 *
 * <p>查询入参：supplierName / supplierCode / currency / hasBalance；
 * 数据权限通过 params.ownerUser 注入（渠道负责人维度）。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Getter
@Setter
public class CrmSupplierFundAccountDto extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 账户ID，未开户为 null */
    private Long id;

    /** 渠道ID */
    private Long supplierId;

    /** 渠道编码，便于与合同号前缀对应 */
    private String supplierCode;

    /** 渠道名称（查询条件 + 展示） */
    private String supplierName;

    /** 渠道状态：1启用 0停用 */
    private Integer supplierStatus;

    /** 渠道是否已删除：1是 0否 */
    private Integer supplierDeleted;

    /** 账户币种 CNY/USD（查询条件 + 展示），未开户时取渠道币种 */
    private String currency;

    /** 渠道负责人（账号ID字符串，与 crm_supplier.owner_user 一致） */
    private String ownerUser;

    /** 渠道负责人姓名 */
    private String ownerName;

    /** 账面余额 */
    private BigDecimal balance;

    /** 冻结金额 */
    private BigDecimal frozenAmount;

    /** 可用余额（余额 - 冻结） */
    private BigDecimal availableBalance;

    /** 累计付款 */
    private BigDecimal totalRecharge;

    /** 累计成本扣减 */
    private BigDecimal totalDeduct;

    /** 累计退回 */
    private BigDecimal totalRefund;

    /** 最近变动时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date lastFlowTime;

    /** 账户状态：1正常 0冻结，未开户按 1 返回 */
    private Integer status;

    /** 查询条件：1 仅有余额 0 仅零余额，空为不限 */
    private Integer hasBalance;

    /** 查询条件：余额下限 */
    private BigDecimal minBalance;

    /** 查询条件：余额上限 */
    private BigDecimal maxBalance;
}
