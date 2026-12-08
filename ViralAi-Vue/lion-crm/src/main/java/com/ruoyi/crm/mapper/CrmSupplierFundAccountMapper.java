package com.ruoyi.crm.mapper;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;

import org.apache.ibatis.annotations.Param;

import com.ruoyi.crm.domain.CrmSupplierFundAccount;
import com.ruoyi.crm.dto.CrmSupplierFundAccountDto;
import com.ruoyi.crm.dto.CrmSupplierFundOptionDto;
import com.ruoyi.crm.dto.CrmSupplierFundSummaryVo;

/**
 * 渠道资金账户Mapper接口
 *
 * <p>账户唯一键为 {@code (supplier_id, currency)}，按渠道取账户时必须带币种。
 * 由于渠道币种单一，正常一个渠道只有一行。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
public interface CrmSupplierFundAccountMapper
{
    /**
     * 账户列表：以渠道为主表左连账户，保证未开户渠道也出现（余额 0）
     *
     * @param query 查询条件
     * @return 列表
     */
    public List<CrmSupplierFundAccountDto> selectAccountList(CrmSupplierFundAccountDto query);

    /**
     * 账户详情（含渠道名称、编码、负责人）
     *
     * @param supplierId 渠道ID
     * @param currency 币种
     * @return 详情
     */
    public CrmSupplierFundAccountDto selectAccountDetail(@Param("supplierId") Long supplierId,
                                                         @Param("currency") String currency);

    /**
     * 按渠道 + 币种查询账户
     *
     * @param supplierId 渠道ID
     * @param currency 币种
     * @return 账户，不存在返回 null
     */
    public CrmSupplierFundAccount selectBySupplierId(@Param("supplierId") Long supplierId,
                                                     @Param("currency") String currency);

    /**
     * 按渠道 + 币种查询账户并加行锁（所有余额变动的入口）
     *
     * @param supplierId 渠道ID
     * @param currency 币种
     * @return 账户
     */
    public CrmSupplierFundAccount selectBySupplierIdForUpdate(@Param("supplierId") Long supplierId,
                                                              @Param("currency") String currency);

    /**
     * 按账户ID加行锁（撤销/原路退回场景）
     *
     * @param id 账户ID
     * @return 账户
     */
    public CrmSupplierFundAccount selectByIdForUpdate(@Param("id") Long id);

    /**
     * 新增账户
     *
     * @param account 账户
     * @return 结果
     */
    public int insertAccount(CrmSupplierFundAccount account);

    /**
     * 更新余额与累计项（乐观锁：version 不匹配则不更新）
     *
     * @param id 账户ID
     * @param balance 新余额
     * @param totalRecharge 累计付款
     * @param totalDeduct 累计成本扣减
     * @param totalRefund 累计退回
     * @param lastFlowTime 最近变动时间
     * @param version 期望版本号
     * @return 影响行数，0 表示版本冲突
     */
    public int updateAccountBalance(@Param("id") Long id,
                                    @Param("balance") BigDecimal balance,
                                    @Param("totalRecharge") BigDecimal totalRecharge,
                                    @Param("totalDeduct") BigDecimal totalDeduct,
                                    @Param("totalRefund") BigDecimal totalRefund,
                                    @Param("lastFlowTime") Date lastFlowTime,
                                    @Param("version") Integer version);

    /**
     * 资金汇总（页签顶部），按币种独立统计
     *
     * @param monthStart 本月起始时间
     * @param ownerUser 数据权限负责人（为空不限）
     * @param currency 币种
     * @return 汇总
     */
    public CrmSupplierFundSummaryVo selectFundSummary(@Param("monthStart") Date monthStart,
                                                      @Param("ownerUser") String ownerUser,
                                                      @Param("currency") String currency);

    /**
     * 查询全部账户（账实校验用）
     *
     * @return 账户列表
     */
    public List<CrmSupplierFundAccount> selectAllAccounts();

    /**
     * 渠道下拉选项（仅启用且未删除），带币种
     *
     * @param ownerUser 数据权限负责人（为空不限）
     * @return 选项列表
     */
    public List<CrmSupplierFundOptionDto> selectSupplierOptions(@Param("ownerUser") String ownerUser);
}
