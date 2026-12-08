import request from '@/utils/request'

/**
 * 渠道资金接口
 *
 * 与客户资金（@/api/crm/fund）一一对应，主体为渠道（crm_supplier），
 * 资金方向为「平台付钱给渠道」。权限码独立：crm:fund:supplier:*。
 */

// 渠道资金列表（渠道维度，含未开户渠道）
export function listSupplierFundAccount(query) {
  return request({
    url: '/crm/fund/supplier/account/list',
    method: 'get',
    params: query
  })
}

// 账户详情（币种由后端按渠道计费币种决定，前端不传）
export function getSupplierFundAccount(supplierId) {
  return request({
    url: '/crm/fund/supplier/account/' + supplierId,
    method: 'get'
  })
}

// 顶部汇总（按币种独立统计）
export function getSupplierFundSummary(currency) {
  return request({
    url: '/crm/fund/supplier/summary',
    method: 'get',
    params: { currency }
  })
}

// 渠道资金流水分页
export function listSupplierFundFlow(query) {
  return request({
    url: '/crm/fund/supplier/flow/list',
    method: 'get',
    params: query
  })
}

// 付款单分页
export function listSupplierRecharge(query) {
  return request({
    url: '/crm/fund/supplier/recharge/list',
    method: 'get',
    params: query
  })
}

// 付款登记
export function createSupplierRecharge(data) {
  return request({
    url: '/crm/fund/supplier/recharge',
    method: 'post',
    data
  })
}

// 付款审核（pass=true 入账）
export function auditSupplierRecharge(data) {
  return request({
    url: '/crm/fund/supplier/recharge/audit',
    method: 'post',
    data
  })
}

// 退回单分页
export function listSupplierRefund(query) {
  return request({
    url: '/crm/fund/supplier/refund/list',
    method: 'get',
    params: query
  })
}

// 退回申请
export function createSupplierRefund(data) {
  return request({
    url: '/crm/fund/supplier/refund',
    method: 'post',
    data
  })
}

// 退回审批（pass=true 扣减余额）
export function auditSupplierRefund(data) {
  return request({
    url: '/crm/fund/supplier/refund/audit',
    method: 'post',
    data
  })
}

// 人工调账（direction 1调增 2调减）
export function adjustSupplierFund(data) {
  return request({
    url: '/crm/fund/supplier/adjust',
    method: 'post',
    data
  })
}

// 期初余额批量导入
export function initSupplierFundBalance(data) {
  return request({
    url: '/crm/fund/supplier/init',
    method: 'post',
    data
  })
}

// 账实一致性校验（应返回空数组）
export function checkSupplierFund() {
  return request({
    url: '/crm/fund/supplier/check',
    method: 'get'
  })
}

// 渠道下拉（仅启用渠道，带币种）
export function getSupplierFundOptions() {
  return request({
    url: '/crm/fund/supplier/options',
    method: 'get'
  })
}
