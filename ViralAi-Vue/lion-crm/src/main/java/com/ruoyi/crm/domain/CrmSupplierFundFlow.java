package com.ruoyi.crm.domain;

import java.math.BigDecimal;

import com.ruoyi.common.core.domain.BaseEntity;

import lombok.Getter;
import lombok.Setter;

/**
 * 渠道资金流水对象 crm_supplier_fund_flow
 *
 * <p>只增不改：任何错误都必须用反向流水冲正，不允许修改历史流水，
 * 否则账实校验与审计都会失去意义。</p>
 *
 * <p>{@code (biz_type, biz_id)} 唯一：一张付款单只可能有一条入账流水，
 * 这是付款审核幂等的数据库层保证。</p>
 *
 * <p>字段结构与客户侧 {@code crm_customer_account_flow} 对称，差别在于不含
 * {@code bill_id / contract_id}：渠道侧的关联对象是成本结算单（{@code settle_id}），
 * 而非客户账单。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Getter
@Setter
public class CrmSupplierFundFlow extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 主键 */
    private Long id;

    /** 流水号 SFL-yyyyMMdd-000001 */
    private String flowNo;

    /** 账户ID */
    private Long accountId;

    /** 渠道ID */
    private Long supplierId;

    /** 币种，一律取所属账户币种 */
    private String currency;

    /** 业务类型，见 SupplierFundBizTypeEnum */
    private Integer bizType;

    /** 业务单据ID */
    private Long bizId;

    /** 业务单据编号 */
    private String bizNo;

    /** 方向：1入账（余额增） 2出账（余额减） */
    private Integer direction;

    /** 变动金额（恒为正数） */
    private BigDecimal amount;

    /** 变动前余额 */
    private BigDecimal balanceBefore;

    /** 变动后余额 */
    private BigDecimal balanceAfter;

    /** 关联成本结算单ID（P1 预留） */
    private Long settleId;

    /** 关联成本结算单号（P1 预留） */
    private String settleNo;

    /** 关联账期 yyyy-MM（成本扣减时必填） */
    private String billCycle;

    /** 操作人 */
    private Long operator;

    /** 流水生成时间取 BaseEntity.createTime，避免字段遮蔽父类 */
}
