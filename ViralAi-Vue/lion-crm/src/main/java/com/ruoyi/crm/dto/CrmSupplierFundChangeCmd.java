package com.ruoyi.crm.dto;

import java.math.BigDecimal;

import com.ruoyi.crm.enums.CrmCurrencyEnum;

import lombok.Getter;
import lombok.Setter;

/**
 * 渠道资金变动指令（内部使用）
 *
 * <p>所有渠道账户余额变动都必须通过 {@code CrmSupplierFundLedger.change()} 执行，
 * 由账本统一完成「锁账户 → 校验余额 → 写流水 → 更新余额」，
 * 禁止业务代码直接 update 余额，否则必然出现流水与余额不一致。</p>
 *
 * <p>方向由 {@code bizType} 唯一决定（见 {@code SupplierFundBizTypeEnum}），
 * 调用方只传正数金额，不传方向。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Getter
@Setter
public class CrmSupplierFundChangeCmd
{
    /** 渠道ID */
    private Long supplierId;

    /** 币种 CNY/USD，决定锁定哪个账户；为空按人民币处理 */
    private String currency;

    /**
     * 指定账户ID（可选）
     *
     * <p>撤销类「原路退回」场景必须用原流水的账户，避免账户结构变化后退错账户。</p>
     */
    private Long accountId;

    /** 业务类型编码，见 SupplierFundBizTypeEnum */
    private Integer bizType;

    /** 业务单据ID（唯一键的一部分，决定幂等） */
    private Long bizId;

    /** 业务单据编号，仅用于展示 */
    private String bizNo;

    /** 变动金额，恒为正数 */
    private BigDecimal amount;

    /** 关联成本结算单ID */
    private Long settleId;

    /** 关联成本结算单号 */
    private String settleNo;

    /** 关联账期 yyyy-MM */
    private String billCycle;

    /** 备注 */
    private String remark;

    /** 操作人，为空时取登录用户，无登录上下文回退系统账号 */
    private Long operator;

    /**
     * 便捷构造
     *
     * @param supplierId 渠道ID
     * @param currency 币种，空值按人民币
     * @param bizType 业务类型
     * @param bizId 业务单据ID
     * @param amount 金额（正数）
     * @return 指令
     */
    public static CrmSupplierFundChangeCmd of(Long supplierId, String currency, Integer bizType, Long bizId,
            BigDecimal amount)
    {
        CrmSupplierFundChangeCmd cmd = new CrmSupplierFundChangeCmd();
        cmd.setSupplierId(supplierId);
        cmd.setCurrency(CrmCurrencyEnum.normalize(currency));
        cmd.setBizType(bizType);
        cmd.setBizId(bizId);
        cmd.setAmount(amount);
        return cmd;
    }
}
