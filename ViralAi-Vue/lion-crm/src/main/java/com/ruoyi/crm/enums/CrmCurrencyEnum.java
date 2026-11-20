package com.ruoyi.crm.enums;

import com.ruoyi.common.utils.StringUtils;

/**
 * 币种枚举
 *
 * <p>币种在本系统中只表示「金额的归属口径」，决定扣减哪个资金账户、归入哪一类统计，
 * <b>不参与任何汇率折算</b>：系统内不存汇率、不提供跨币种合计。</p>
 *
 * <p>取值与字典 {@code crm_currency} 保持一致，只允许 CNY / USD 两种：
 * 多一种币种就意味着结算链路多一条分支，没有真实业务需求时不应开放。</p>
 *
 * @author ruoyi
 * @date 2026-11-20
 */
public enum CrmCurrencyEnum
{
    /** 人民币 */
    CNY("CNY", "人民币", "¥"),

    /** 美元 */
    USD("USD", "美元", "$");

    /** 编码，落库值 */
    private final String code;

    /** 中文名称 */
    private final String info;

    /** 展示符号 */
    private final String symbol;

    CrmCurrencyEnum(String code, String info, String symbol)
    {
        this.code = code;
        this.info = info;
        this.symbol = symbol;
    }

    public String getCode()
    {
        return code;
    }

    public String getInfo()
    {
        return info;
    }

    public String getSymbol()
    {
        return symbol;
    }

    /**
     * 按编码取枚举，不区分大小写
     *
     * @param code 编码
     * @return 枚举，未匹配返回 null
     */
    public static CrmCurrencyEnum of(String code)
    {
        if (StringUtils.isEmpty(code))
        {
            return null;
        }
        String normalized = code.trim().toUpperCase();
        for (CrmCurrencyEnum item : values())
        {
            if (item.code.equals(normalized))
            {
                return item;
            }
        }
        return null;
    }

    /**
     * 归一化币种编码：空值回退人民币，非法值抛错
     *
     * <p>历史数据与未改造的调用方都可能不传币种，此时一律按人民币处理，
     * 与存量业务口径一致；传入非法值则必须报错，避免静默落成人民币导致账目错乱。</p>
     *
     * @param code 编码
     * @return 合法编码
     */
    public static String normalize(String code)
    {
        if (StringUtils.isEmpty(code))
        {
            return CNY.code;
        }
        CrmCurrencyEnum item = of(code);
        if (item == null)
        {
            throw new com.ruoyi.common.exception.ServiceException("币种不合法：" + code + "，仅支持 CNY / USD");
        }
        return item.code;
    }

    /**
     * 校验并返回中文名称
     *
     * @param code 编码
     * @return 名称
     */
    public static String infoOf(String code)
    {
        CrmCurrencyEnum item = of(code);
        return item == null ? CNY.info : item.info;
    }
}
