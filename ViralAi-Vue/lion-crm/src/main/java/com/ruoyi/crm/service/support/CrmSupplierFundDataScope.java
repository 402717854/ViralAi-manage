package com.ruoyi.crm.service.support;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.ruoyi.common.core.domain.BaseEntity;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.crm.domain.CrmSupplier;
import com.ruoyi.crm.mapper.CrmSupplierMapper;

/**
 * 渠道资金数据权限
 *
 * <p>按<b>渠道负责人</b>（{@code crm_supplier.owner_user}）过滤，与客户资金
 * （{@link CrmFundDataScope}，按 {@code crm_customer.owner_user}）互为镜像：</p>
 * <ol>
 *   <li>管理员 / 拥有 {@code crm:usage:all} / {@code crm:fund:all} / {@code crm:fund:supplier:all}：不限渠道；</li>
 *   <li>其他账号：仅可见 {@code crm_supplier.owner_user = 当前用户ID} 的渠道；</li>
 *   <li>无登录上下文（定时任务）：不施加过滤。</li>
 * </ol>
 *
 * <p><b>为什么不复用 {@link CrmFinanceDataScope}</b>：后者虽然也是"渠道维度"，但其
 * {@code selectAllSupplierIds()} 实际返回的是「所有出现在未删除合同里的渠道」，
 * SQL 中<b>没有按 owner_user 过滤</b>。它用于对账看板这类"全公司可看"的统计尚可，
 * 但直接套到资金余额上，会让任何登录账号都能看到全部渠道的预付款余额。
 * 资金是敏感数据，因此单独按负责人维度实现，并在此显式记录该差异。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@Component
public class CrmSupplierFundDataScope
{
    /** 渠道资金全量查看权限 */
    public static final String PERM_ALL = "crm:fund:supplier:all";

    /** 财务对账全量查看权限（已持有该权限的账号同样视为全量） */
    private static final String PERM_FINANCE_ALL = "crm:usage:all";

    /** 客户资金全量查看权限（资金岗通常两侧都要看） */
    private static final String PERM_FUND_ALL = "crm:fund:all";

    @Autowired
    private CrmSupplierMapper crmSupplierMapper;

    /**
     * 当前是否存在登录上下文
     *
     * @return true 有登录用户
     */
    public boolean hasLoginContext()
    {
        try
        {
            return SecurityUtils.getUserId() != null;
        }
        catch (Exception e)
        {
            return false;
        }
    }

    /**
     * 是否不限渠道
     *
     * @return true 全量可见
     */
    public boolean hasAllScope()
    {
        if (!hasLoginContext())
        {
            return true;
        }
        if (SecurityUtils.isAdmin())
        {
            return true;
        }
        try
        {
            return SecurityUtils.hasPermi(PERM_ALL)
                    || SecurityUtils.hasPermi(PERM_FINANCE_ALL)
                    || SecurityUtils.hasPermi(PERM_FUND_ALL);
        }
        catch (Exception e)
        {
            return false;
        }
    }

    /**
     * 当前账号可见范围对应的负责人ID
     *
     * @return null 表示不限渠道；否则为当前用户ID字符串
     */
    public String scopeOwnerUser()
    {
        if (hasAllScope())
        {
            return null;
        }
        try
        {
            Long userId = SecurityUtils.getUserId();
            if (userId == null)
            {
                return null;
            }
            return String.valueOf(userId);
        }
        catch (Exception e)
        {
            return null;
        }
    }

    /**
     * 为列表查询追加数据权限条件（写入 params.ownerUser）
     *
     * @param query 查询对象
     */
    public void applyScope(BaseEntity query)
    {
        String owner = scopeOwnerUser();
        if (owner == null)
        {
            return;
        }
        query.getParams().put("ownerUser", owner);
    }

    /**
     * 校验指定渠道是否在数据权限范围内
     *
     * @param supplierId 渠道ID
     */
    public void assertSupplierAccessible(Long supplierId)
    {
        String owner = scopeOwnerUser();
        if (owner == null || supplierId == null)
        {
            return;
        }
        CrmSupplier supplier = crmSupplierMapper.selectCrmSupplierById(supplierId);
        if (supplier == null)
        {
            throw new ServiceException("渠道不存在");
        }
        if (!owner.equals(supplier.getOwnerUser()))
        {
            throw new ServiceException("无权操作该渠道的资金");
        }
    }
}
