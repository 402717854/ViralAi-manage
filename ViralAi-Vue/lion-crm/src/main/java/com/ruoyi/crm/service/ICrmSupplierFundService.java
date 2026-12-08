package com.ruoyi.crm.service;

import java.util.List;

import com.ruoyi.crm.dto.CrmFundAuditVo;
import com.ruoyi.crm.dto.CrmSupplierFundAccountDto;
import com.ruoyi.crm.dto.CrmSupplierFundAdjustVo;
import com.ruoyi.crm.dto.CrmSupplierFundCheckVo;
import com.ruoyi.crm.dto.CrmSupplierFundFlowDto;
import com.ruoyi.crm.dto.CrmSupplierFundInitVo;
import com.ruoyi.crm.dto.CrmSupplierFundOptionDto;
import com.ruoyi.crm.dto.CrmSupplierFundRechargeVo;
import com.ruoyi.crm.dto.CrmSupplierFundRefundVo;
import com.ruoyi.crm.dto.CrmSupplierFundSummaryVo;
import com.ruoyi.crm.dto.CrmSupplierRechargeDto;
import com.ruoyi.crm.dto.CrmSupplierRefundDto;
import com.ruoyi.crm.domain.CrmSupplierFundFlow;

/**
 * 渠道资金Service接口
 *
 * <p>与客户资金 {@link ICrmFundService} 能力一一对应：账户/流水/付款单/退回单/调账/期初导入/账实校验。
 * 差异只在主体（渠道而非客户）与资金方向（平台付钱而非收钱）。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
public interface ICrmSupplierFundService
{
    /**
     * 渠道资金列表（渠道维度，含未开户渠道）
     *
     * @param query 查询条件
     * @return 列表
     */
    public List<CrmSupplierFundAccountDto> selectAccountList(CrmSupplierFundAccountDto query);

    /**
     * 账户详情
     *
     * @param supplierId 渠道ID
     * @return 详情
     */
    public CrmSupplierFundAccountDto selectAccountDetail(Long supplierId);

    /**
     * 顶部汇总（按币种独立统计）
     *
     * @param currency 币种
     * @return 汇总
     */
    public CrmSupplierFundSummaryVo selectSummary(String currency);

    /**
     * 资金流水分页
     *
     * @param query 查询条件
     * @return 列表
     */
    public List<CrmSupplierFundFlowDto> selectFlowList(CrmSupplierFundFlowDto query);

    /**
     * 付款单分页
     *
     * @param query 查询条件
     * @return 列表
     */
    public List<CrmSupplierRechargeDto> selectRechargeList(CrmSupplierRechargeDto query);

    /**
     * 退回单分页
     *
     * @param query 查询条件
     * @return 列表
     */
    public List<CrmSupplierRefundDto> selectRefundList(CrmSupplierRefundDto query);

    /**
     * 渠道下拉选项（启用且未删除，带币种）
     *
     * @return 选项列表
     */
    public List<CrmSupplierFundOptionDto> selectSupplierOptions();

    /**
     * 付款登记
     *
     * @param vo 请求对象
     * @return 付款单号
     */
    public String createRecharge(CrmSupplierFundRechargeVo vo);

    /**
     * 付款审核（通过即入账）
     *
     * @param vo 审核请求
     */
    public void auditRecharge(CrmFundAuditVo vo);

    /**
     * 退回申请
     *
     * @param vo 请求对象
     * @return 退回单号
     */
    public String createRefund(CrmSupplierFundRefundVo vo);

    /**
     * 退回审批（通过即扣减余额）
     *
     * @param vo 审核请求
     */
    public void auditRefund(CrmFundAuditVo vo);

    /**
     * 人工调账
     *
     * @param vo 请求对象
     * @return 生成的流水
     */
    public CrmSupplierFundFlow adjust(CrmSupplierFundAdjustVo vo);

    /**
     * 期初余额批量导入
     *
     * @param vo 请求对象
     * @return 成功条数
     */
    public int importInitBalance(CrmSupplierFundInitVo vo);

    /**
     * 账实一致性校验
     *
     * @return 差异列表，空表示一致
     */
    public List<CrmSupplierFundCheckVo> checkConsistency();

    /**
     * 待审核付款单数
     *
     * @return 条数
     */
    public int countPendingRecharge();
}
