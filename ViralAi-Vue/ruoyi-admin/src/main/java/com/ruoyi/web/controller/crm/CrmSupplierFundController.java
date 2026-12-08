package com.ruoyi.web.controller.crm;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.annotation.RepeatSubmit;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.core.page.TableDataInfo;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.crm.dto.CrmFundAuditVo;
import com.ruoyi.crm.dto.CrmSupplierFundAccountDto;
import com.ruoyi.crm.dto.CrmSupplierFundAdjustVo;
import com.ruoyi.crm.dto.CrmSupplierFundInitVo;
import com.ruoyi.crm.dto.CrmSupplierFundRechargeVo;
import com.ruoyi.crm.dto.CrmSupplierFundRefundVo;
import com.ruoyi.crm.dto.CrmSupplierFundFlowDto;
import com.ruoyi.crm.dto.CrmSupplierRechargeDto;
import com.ruoyi.crm.dto.CrmSupplierRefundDto;
import com.ruoyi.crm.service.ICrmSupplierFundService;

/**
 * 渠道资金Controller
 *
 * <p>客户资金（{@code /crm/fund/**}）的镜像：主体是渠道（{@code crm_supplier}）而非客户，
 * 资金方向是「平台付钱给渠道」而非「客户付钱给平台」。</p>
 *
 * <p>接口清单：</p>
 * <pre>
 * GET    /crm/fund/supplier/account/list      渠道资金列表（含未开户渠道）
 * GET    /crm/fund/supplier/account/{id}      账户详情
 * GET    /crm/fund/supplier/summary           顶部汇总（按币种独立统计）
 * GET    /crm/fund/supplier/flow/list         资金流水分页
 * GET    /crm/fund/supplier/recharge/list     付款单分页
 * POST   /crm/fund/supplier/recharge          付款登记
 * POST   /crm/fund/supplier/recharge/audit    付款审核（通过即入账）
 * GET    /crm/fund/supplier/refund/list       退回单分页
 * POST   /crm/fund/supplier/refund            退回申请
 * POST   /crm/fund/supplier/refund/audit      退回审批（通过即扣余额）
 * POST   /crm/fund/supplier/adjust            人工调账
 * POST   /crm/fund/supplier/init              期初余额批量导入
 * GET    /crm/fund/supplier/check             账实一致性校验
 * GET    /crm/fund/supplier/options           渠道下拉（带币种）
 * </pre>
 *
 * <p>权限码与客户端刻意分离（{@code crm:fund:supplier:*}）：客户侧是收入口径、
 * 渠道侧是成本口径，通常不是同一岗位操作，必须能单独授予。</p>
 *
 * @author ruoyi
 * @date 2026-12-08
 */
@RestController
@RequestMapping("/crm/fund/supplier")
public class CrmSupplierFundController extends BaseController
{
    @Autowired
    private ICrmSupplierFundService crmSupplierFundService;

    /**
     * 渠道资金列表
     */
    @PreAuthorize("@ss.hasPermi('crm:fund:supplier:list')")
    @GetMapping("/account/list")
    public TableDataInfo accountList(CrmSupplierFundAccountDto query)
    {
        startPage();
        List<CrmSupplierFundAccountDto> list = crmSupplierFundService.selectAccountList(query);
        return getDataTable(list);
    }

    /**
     * 账户详情
     */
    @PreAuthorize("@ss.hasPermi('crm:fund:supplier:list')")
    @GetMapping("/account/{supplierId}")
    public AjaxResult accountDetail(@PathVariable("supplierId") Long supplierId)
    {
        return success(crmSupplierFundService.selectAccountDetail(supplierId));
    }

    /**
     * 顶部汇总
     */
    @PreAuthorize("@ss.hasPermi('crm:fund:supplier:list')")
    @GetMapping("/summary")
    public AjaxResult summary(@RequestParam(value = "currency", required = false) String currency)
    {
        return success(crmSupplierFundService.selectSummary(currency));
    }

    /**
     * 资金流水分页
     */
    @PreAuthorize("@ss.hasPermi('crm:fund:supplier:list')")
    @GetMapping("/flow/list")
    public TableDataInfo flowList(CrmSupplierFundFlowDto query)
    {
        startPage();
        List<CrmSupplierFundFlowDto> list = crmSupplierFundService.selectFlowList(query);
        return getDataTable(list);
    }

    /**
     * 付款单分页
     */
    @PreAuthorize("@ss.hasPermi('crm:fund:supplier:list')")
    @GetMapping("/recharge/list")
    public TableDataInfo rechargeList(CrmSupplierRechargeDto query)
    {
        startPage();
        List<CrmSupplierRechargeDto> list = crmSupplierFundService.selectRechargeList(query);
        return getDataTable(list);
    }

    /**
     * 付款登记
     */
    @PreAuthorize("@ss.hasPermi('crm:fund:supplier:recharge')")
    @Log(title = "渠道付款", businessType = BusinessType.INSERT)
    @RepeatSubmit
    @PostMapping("/recharge")
    public AjaxResult recharge(@RequestBody CrmSupplierFundRechargeVo vo)
    {
        return success(crmSupplierFundService.createRecharge(vo));
    }

    /**
     * 付款审核（通过即入账）
     */
    @PreAuthorize("@ss.hasPermi('crm:fund:supplier:recharge-audit')")
    @Log(title = "渠道付款审核", businessType = BusinessType.UPDATE)
    @RepeatSubmit
    @PostMapping("/recharge/audit")
    public AjaxResult auditRecharge(@RequestBody CrmFundAuditVo vo)
    {
        crmSupplierFundService.auditRecharge(vo);
        return success();
    }

    /**
     * 退回单分页
     */
    @PreAuthorize("@ss.hasPermi('crm:fund:supplier:list')")
    @GetMapping("/refund/list")
    public TableDataInfo refundList(CrmSupplierRefundDto query)
    {
        startPage();
        List<CrmSupplierRefundDto> list = crmSupplierFundService.selectRefundList(query);
        return getDataTable(list);
    }

    /**
     * 退回申请
     */
    @PreAuthorize("@ss.hasPermi('crm:fund:supplier:refund')")
    @Log(title = "渠道退回", businessType = BusinessType.INSERT)
    @RepeatSubmit
    @PostMapping("/refund")
    public AjaxResult refund(@RequestBody CrmSupplierFundRefundVo vo)
    {
        return success(crmSupplierFundService.createRefund(vo));
    }

    /**
     * 退回审批（通过即扣减余额）
     */
    @PreAuthorize("@ss.hasPermi('crm:fund:supplier:refund-audit')")
    @Log(title = "渠道退回审批", businessType = BusinessType.UPDATE)
    @RepeatSubmit
    @PostMapping("/refund/audit")
    public AjaxResult auditRefund(@RequestBody CrmFundAuditVo vo)
    {
        crmSupplierFundService.auditRefund(vo);
        return success();
    }

    /**
     * 人工调账
     */
    @PreAuthorize("@ss.hasPermi('crm:fund:supplier:adjust')")
    @Log(title = "渠道人工调账", businessType = BusinessType.UPDATE)
    @RepeatSubmit
    @PostMapping("/adjust")
    public AjaxResult adjust(@RequestBody CrmSupplierFundAdjustVo vo)
    {
        return success(crmSupplierFundService.adjust(vo));
    }

    /**
     * 期初余额批量导入
     */
    @PreAuthorize("@ss.hasPermi('crm:fund:supplier:adjust')")
    @Log(title = "渠道期初余额导入", businessType = BusinessType.INSERT)
    @RepeatSubmit
    @PostMapping("/init")
    public AjaxResult init(@RequestBody CrmSupplierFundInitVo vo)
    {
        int success = crmSupplierFundService.importInitBalance(vo);
        return AjaxResult.success("导入成功 " + success + " 条", success);
    }

    /**
     * 账实一致性校验（应返回空数组）
     */
    @PreAuthorize("@ss.hasPermi('crm:fund:supplier:list')")
    @GetMapping("/check")
    public AjaxResult check()
    {
        List<?> mismatches = crmSupplierFundService.checkConsistency();
        return success(mismatches);
    }

    /**
     * 渠道下拉（启用渠道 + 币种）
     *
     * <p>付款登记弹窗的数据源：必须带币种，前端才能只读展示记账币种与金额符号。</p>
     */
    @GetMapping("/options")
    public AjaxResult options()
    {
        return success(crmSupplierFundService.selectSupplierOptions());
    }
}
