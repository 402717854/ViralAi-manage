/**
 * CRM 多币种前端公共工具
 *
 * 口径（与《客户账户多币种-需求文档》一致）：
 * 1. 币种只做「归属」，不做「换算」——任何场景都不允许把 USD 折成 CNY 合计；
 * 2. 币种第一事实来源是渠道（crm_supplier.currency），合同/明细/账单均为继承或快照；
 * 3. 金额展示必须带对应币种符号，禁止跨币种加总。
 */

/** 默认币种：存量数据全部为人民币 */
export const DEFAULT_CURRENCY = 'CNY'

/** 币种字典（与后端 CrmCurrencyEnum 保持一致） */
export const CURRENCY_OPTIONS = [
  { value: 'CNY', label: '人民币', symbol: '¥', short: 'RMB' },
  { value: 'USD', label: '美元', symbol: '$', short: 'USD' }
]

const CURRENCY_MAP = CURRENCY_OPTIONS.reduce((acc, item) => {
  acc[item.value] = item
  return acc
}, {})

/** 币种下拉选项（Element Plus 直接可用） */
export function currencySelectOptions() {
  return CURRENCY_OPTIONS.map((item) => ({ value: item.value, label: item.label }))
}

/** 归一化币种：空值回退人民币，非法值原样返回（由后端兜底校验） */
export function normalizeCurrency(code) {
  if (code === null || code === undefined || code === '') {
    return DEFAULT_CURRENCY
  }
  return String(code).toUpperCase()
}

/** 币种名称，如 CNY -> 人民币 */
export function currencyLabel(code) {
  const item = CURRENCY_MAP[normalizeCurrency(code)]
  return item ? item.label : normalizeCurrency(code)
}

/** 币种符号，如 CNY -> ¥ */
export function currencySymbol(code) {
  const item = CURRENCY_MAP[normalizeCurrency(code)]
  return item ? item.symbol : ''
}

/** 金额格式化：带币种符号，保留 2 位小数，入参非法时返回 '-' */
export function formatCurrencyAmount(amount, code) {
  if (amount === null || amount === undefined || amount === '') {
    return '-'
  }
  const num = Number(amount)
  if (Number.isNaN(num)) {
    return '-'
  }
  return currencySymbol(code) + num.toFixed(2)
}

/** 纯数字金额格式化（千分位 + 2 位小数），用于表格右对齐列 */
export function formatAmount(amount) {
  if (amount === null || amount === undefined || amount === '') {
    return '-'
  }
  const num = Number(amount)
  if (Number.isNaN(num)) {
    return '-'
  }
  return num.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

/** 币种标签类型：人民币 primary，美元 warning，便于列表快速区分 */
export function currencyTagType(code) {
  return normalizeCurrency(code) === 'USD' ? 'warning' : 'primary'
}
