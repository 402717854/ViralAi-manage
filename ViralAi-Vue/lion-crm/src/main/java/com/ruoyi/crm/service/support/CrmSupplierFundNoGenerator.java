package com.ruoyi.crm.service.support;

import java.text.SimpleDateFormat;
import java.util.Date;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.crm.mapper.SysNoGeneratorMapper;

/**
 * 渠道资金单据编号生成器
 *
 * <p>四类编号：付款单 {@code SRC-yyyyMMdd-000001}、退回单 {@code SRF-yyyyMMdd-000001}、
 * 调账单 {@code SAD-yyyyMMdd-000001}、资金流水 {@code SFL-yyyyMMdd-000001}。</p>
 *
 * <p>前缀与客户侧（RC/RF/AD/FL）刻意区分：单号本身就能反推主体，
 * 财务拿一个单号不会在「客户充值单」与「渠道付款单」之间查错表。</p>
 *
 * <p>序列在 sys_no_generator 内按 biz_type + gen_date 自增，唯一索引兜底并发。
 * 用 REQUIRES_NEW 独立事务：业务回滚时已分配序号不回滚，避免号码复用。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Service
public class CrmSupplierFundNoGenerator
{
    /** 付款单业务类型 */
    private static final String BIZ_RECHARGE = "supplier_fund_recharge";

    /** 退回单业务类型 */
    private static final String BIZ_REFUND = "supplier_fund_refund";

    /** 流水业务类型 */
    private static final String BIZ_FLOW = "supplier_fund_flow";

    /** 调账单业务类型 */
    private static final String BIZ_ADJUST = "supplier_fund_adjust";

    /** 序列位数 */
    private static final int SEQ_LENGTH = 6;

    /** 序列作用域固定值（渠道资金单号不按渠道分段，便于全局检索） */
    private static final String SCOPE = "0";

    @Autowired
    private SysNoGeneratorMapper sysNoGeneratorMapper;

    /**
     * 生成付款单号
     *
     * <p>@Transactional 必须落在 public 方法上：本类内部调用（this.next）不经过代理，
     * 写在私有方法上会静默退化为普通调用，独立事务失效。</p>
     *
     * @return SRC-yyyyMMdd-000001
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public String generateRechargeNo()
    {
        return next(BIZ_RECHARGE, "SRC");
    }

    /**
     * 生成退回单号
     *
     * @return SRF-yyyyMMdd-000001
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public String generateRefundNo()
    {
        return next(BIZ_REFUND, "SRF");
    }

    /**
     * 生成资金流水号
     *
     * @return SFL-yyyyMMdd-000001
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public String generateFlowNo()
    {
        return next(BIZ_FLOW, "SFL");
    }

    /**
     * 生成调账单号
     *
     * @return SAD-yyyyMMdd-000001
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public String generateAdjustNo()
    {
        return next(BIZ_ADJUST, "SAD");
    }

    /**
     * 分配序号并拼装编号
     *
     * @param bizType 业务类型
     * @param prefix 编号前缀
     * @return 编号
     */
    private String next(String bizType, String prefix)
    {
        String day = new SimpleDateFormat("yyyyMMdd").format(new Date());
        sysNoGeneratorMapper.incrementSeq(bizType, SCOPE, day);
        Integer seq = sysNoGeneratorMapper.selectSeq(bizType, SCOPE, day);
        if (seq == null || seq <= 0)
        {
            throw new ServiceException("单据编号生成失败，请重试");
        }
        return prefix + "-" + day + "-" + String.format("%0" + SEQ_LENGTH + "d", seq);
    }
}
