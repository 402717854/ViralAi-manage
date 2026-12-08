package com.ruoyi.crm.enums;

/**
 * 渠道资金流水业务类型
 *
 * <p>与客户侧 {@link CustomerFundBizTypeEnum} 结构一致但语义不同：客户侧是「收钱」，
 * 渠道侧是「付钱」。方向由业务类型唯一决定，调用方只传正数金额、不传方向，
 * 避免出现「付款却记成出账」这类致命错账。</p>
 *
 * <p><b>方向口径</b>：{@code direction} 表示「对该账户余额的影响」，不表示真实资金流向。</p>
 * <ul>
 *   <li>付款给渠道 → 平台在该渠道的预付款增加 → 入账（1）</li>
 *   <li>渠道消耗成本 → 预付款减少 → 出账（2）</li>
 *   <li>渠道把预付款退回平台 → 预付款减少 → <b>出账（2）</b>，与客户退款同方向</li>
 * </ul>
 * <p>若按真实资金流向定义，渠道退回会是入账、客户退款是出账，同一个 direction 字段
 * 在两张表里含义相反，任何双表 UNION 报表都会出错。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
public enum SupplierFundBizTypeEnum
{
    /** 付款：平台向渠道付款入账 */
    RECHARGE(1, "付款", 1),

    /** 成本扣减：渠道消耗导致的预付款减少 */
    DEDUCT(2, "成本扣减", 2),

    /** 退回：渠道将预付款退回平台 */
    REFUND(3, "退回", 2),

    /** 人工调增 */
    ADJUST_ADD(4, "人工调增", 1),

    /** 人工调减 */
    ADJUST_SUB(5, "人工调减", 2),

    /** 冲销退回：负数结算/冲销场景把钱记回渠道账户 */
    REVERSE(6, "冲销退回", 1),

    /** 期初余额：上线切换时导入的历史预付款余额 */
    INIT(7, "期初余额", 1),

    /** 成本扣减撤销：红冲已扣减的成本 */
    DEDUCT_CANCEL(8, "成本扣减撤销", 1),

    /** 撤销冲销：撤销「冲销退回」时把钱扣回，方向必须与冲销退回相反 */
    REVERSE_CANCEL(9, "撤销冲销", 2);

    /** 入账方向 */
    public static final int DIRECTION_IN = 1;

    /** 出账方向 */
    public static final int DIRECTION_OUT = 2;

    private final Integer code;

    private final String name;

    private final Integer direction;

    SupplierFundBizTypeEnum(Integer code, String name, Integer direction)
    {
        this.code = code;
        this.name = name;
        this.direction = direction;
    }

    public Integer getCode()
    {
        return code;
    }

    public String getName()
    {
        return name;
    }

    public Integer getDirection()
    {
        return direction;
    }

    /**
     * 是否入账方向
     *
     * @return true 入账（余额增加）
     */
    public boolean isIncome()
    {
        return DIRECTION_IN == direction;
    }

    /**
     * 按编码获取枚举
     *
     * @param code 编码
     * @return 枚举，未匹配返回 null
     */
    public static SupplierFundBizTypeEnum getByCode(Integer code)
    {
        if (code == null)
        {
            return null;
        }
        for (SupplierFundBizTypeEnum item : values())
        {
            if (item.code.equals(code))
            {
                return item;
            }
        }
        return null;
    }

    /**
     * 业务类型名称（未匹配返回占位符）
     *
     * @param code 编码
     * @return 名称
     */
    public static String nameOf(Integer code)
    {
        SupplierFundBizTypeEnum item = getByCode(code);
        return item == null ? "-" : item.getName();
    }
}
