package com.ruoyi.crm.mapper;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;

import org.apache.ibatis.annotations.Param;

import com.ruoyi.crm.domain.CrmCustomerAccount;
import com.ruoyi.crm.dto.CrmCustomerAccountDto;
import com.ruoyi.crm.dto.CrmFundSummaryVo;

/**
 * 客户资金账户Mapper接口
 *
 * <p>账户唯一键为 {@code (customer_id, currency)}，因此所有按客户取账户的方法
 * 都必须带币种：只传客户会命中多行（人民币账户 + 美元账户）。</p>
 *
 * @author ruoyi
 * @date 2026-11-20
 */
public interface CrmCustomerAccountMapper
{
    /**
     * 账户列表：以「客户 × 币种」为主表左连账户，保证无余额的账户行也能查到（余额显示 0）
     *
     * @param query 查询条件（含 currency，为空表示两个币种都返回）
     * @return 列表
     */
    public List<CrmCustomerAccountDto> selectAccountList(CrmCustomerAccountDto query);

    /**
     * 账户详情（含客户名称、负责人）
     *
     * @param customerId 客户ID
     * @param currency 币种
     * @return 详情
     */
    public CrmCustomerAccountDto selectAccountDetail(@Param("customerId") Long customerId,
                                                     @Param("currency") String currency);

    /**
     * 按客户 + 币种查询账户
     *
     * @param customerId 客户ID
     * @param currency 币种
     * @return 账户，不存在返回 null
     */
    public CrmCustomerAccount selectByCustomerId(@Param("customerId") Long customerId,
                                                 @Param("currency") String currency);

    /**
     * 按客户 + 币种查询账户并加行锁（所有余额变动的入口）
     *
     * @param customerId 客户ID
     * @param currency 币种
     * @return 账户
     */
    public CrmCustomerAccount selectByCustomerIdForUpdate(@Param("customerId") Long customerId,
                                                          @Param("currency") String currency);

    /**
     * 按账户ID加行锁（撤销结算等「原路退回」场景）
     *
     * @param id 账户ID
     * @return 账户
     */
    public CrmCustomerAccount selectByIdForUpdate(@Param("id") Long id);

    /**
     * 新增账户
     *
     * @param account 账户
     * @return 结果
     */
    public int insertAccount(CrmCustomerAccount account);

    /**
     * 更新余额与累计项（乐观锁：version 不匹配则不更新）
     *
     * @param id 账户ID
     * @param balance 新余额
     * @param totalRecharge 累计充值
     * @param totalDeduct 累计扣减
     * @param totalRefund 累计退款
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
     * 资金汇总（列表页顶部），按币种独立统计
     *
     * @param monthStart 本月起始时间
     * @param ownerUser 数据权限负责人（为空不限）
     * @param currency 币种
     * @return 汇总
     */
    public CrmFundSummaryVo selectFundSummary(@Param("monthStart") Date monthStart,
                                              @Param("ownerUser") String ownerUser,
                                              @Param("currency") String currency);

    /**
     * 查询全部账户（日终校验用）
     *
     * @return 账户列表
     */
    public List<CrmCustomerAccount> selectAllAccounts();
}
