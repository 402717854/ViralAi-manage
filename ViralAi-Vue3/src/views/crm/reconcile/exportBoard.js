/**
 * 渠道对账看板全量导出（纯前端实现）
 *
 * 数据源：看板接口 /crm/usage/board 已一次性返回全量数据（汇总表前端分页、排行 TOP10），
 * 因此导出无需后端新增接口，直接在浏览器侧组表 + 生成 xlsx。
 *
 * 导出口径与页面严格一致：
 * 1. 币种只归属不换算，一次只导一个币种；
 * 2. 金额保留 8 位小数（与页面展示位数一致），且以数值写入，方便财务在 Excel 里继续汇总；
 * 3. 百分比以「裸数值 + 表头标注 (%)」写入，避免 Excel 把 23.45% 再除以 100。
 */

import { exportXlsx } from "@/utils/exportXlsx"
import { currencyLabel, currencySymbol, normalizeCurrency } from "@/utils/crmCurrency"
import { parseTime } from "@/utils/ruoyi"

/** 单元格显式指定类型，用于概览表这种「同一列数值与文本混排」的场景 */
function cell(value, type) {
  return { value, type }
}

function buildOverviewRows(board, currency, generatedAt) {
  const symbol = currencySymbol(currency)
  const stats = board.customerSupplierStats || []
  const rank = board.supplierCostRank || []
  return [
    [cell("账期", "text"), cell(board.billCycle, "text"), "按网关调用时间归属账期"],
    [
      cell("币种", "text"),
      cell(`${currencyLabel(currency)}（${normalizeCurrency(currency)}）`, "text"),
      "人民币与美元分别统计，不做汇率折算"
    ],
    [cell("调用次数", "text"), cell(board.totalCalls, "int"), "含匹配失败的用量"],
    [cell("总 token", "text"), cell(board.totalTokens, "int"), "仅统计匹配成功的用量"],
    [cell("应收总额", "text"), cell(board.totalSellAmount, "money"), `${symbol} 仅统计匹配成功的用量`],
    [cell("成本总额", "text"), cell(board.totalCostAmount, "money"), `${symbol} 仅统计匹配成功的用量`],
    [cell("毛利总额", "text"), cell(board.totalGrossProfit, "money"), `${symbol} 应收 - 成本`],
    [cell("毛利率", "text"), cell(board.profitRate, "rate"), "毛利 / 应收，单位 %"],
    [cell("异常用量条数", "text"), cell(board.abnormalCount, "int"), "匹配失败或金额校验异常的用量"],
    [cell("异常占比", "text"), cell(board.abnormalRate, "rate"), "异常条数 / 调用次数，单位 %"],
    [cell("已生成账单数", "text"), cell(board.billCount, "int"), "账期内已生成的渠道账单数"],
    [cell("待处理差异数", "text"), cell(board.pendingDiffCount, "int"), "账单与台账比对后未处理的差异"],
    [cell("客户 × 渠道组合数", "text"), cell(stats.length, "int"), "明细表数据行数"],
    [cell("渠道成本排行条数", "text"), cell(rank.length, "int"), "按成本倒序，最多 10 条"],
    [cell("导出时间", "text"), cell(generatedAt, "text"), "前端生成，取自当前看板查询结果"]
  ]
}

/**
 * 明细行映射
 *
 * 刻意不导出 customerId / supplierId：后端以 JSON number 下发 Long，
 * 19 位雪花 ID 在 JS 侧已被 Number 截断（如 ...789 变成 ...800），
 * 导出带 ID 会给对账留下「看似精确、实际已被四舍五入」的错误依据，
 * 因此只导出看板上可见的客户名 + 渠道名。
 */
function buildStatRows(list) {
  return list.map((item, index) => ({
    index: index + 1,
    customerName: item.customerName || "-",
    supplierName: item.supplierName || "-",
    totalCalls: item.totalCalls,
    totalTokens: item.totalTokens,
    totalSellAmount: item.totalSellAmount,
    totalCostAmount: item.totalCostAmount,
    totalGrossProfit: item.totalGrossProfit,
    profitRate: item.profitRate,
    contractCount: item.contractCount,
    abnormalCount: item.abnormalCount,
    abnormalRate: item.abnormalRate
  }))
}

function buildRankRows(list) {
  return list.map((item, index) => ({
    rank: index + 1,
    supplierName: item.supplierName || "-",
    totalCalls: item.totalCalls,
    totalTokens: item.totalTokens,
    totalSellAmount: item.totalSellAmount,
    totalCostAmount: item.totalCostAmount,
    totalGrossProfit: item.totalGrossProfit,
    costRate: item.costRate,
    profitRate: item.profitRate
  }))
}

function moneyColumn(title, symbol, key, width = 20) {
  return { title: `${title}(${symbol})`, key, type: "money", width }
}

/**
 * 组装看板三张表的定义
 */
export function buildReconcileSheets(board, currency, generatedAt) {
  const symbol = currencySymbol(currency)
  const stats = board.customerSupplierStats || []
  const rank = board.supplierCostRank || []
  return [
    {
      name: "看板概览",
      columns: [
        { title: "项目", key: 0, width: 22, type: "text" },
        { title: "数值", key: 1, width: 26, type: "text" },
        { title: "口径说明", key: 2, width: 46, type: "text" }
      ],
      rows: buildOverviewRows(board, currency, generatedAt)
    },
    {
      name: "客户渠道对账汇总",
      columns: [
        { title: "序号", key: "index", type: "int", width: 8 },
        { title: "客户", key: "customerName", type: "text", width: 26 },
        { title: "渠道", key: "supplierName", type: "text", width: 22 },
        { title: "调用数", key: "totalCalls", type: "int", width: 12 },
        { title: "token", key: "totalTokens", type: "int", width: 16 },
        moneyColumn("应收", symbol, "totalSellAmount"),
        moneyColumn("成本", symbol, "totalCostAmount"),
        moneyColumn("毛利", symbol, "totalGrossProfit"),
        { title: "毛利率(%)", key: "profitRate", type: "rate", width: 12 },
        { title: "合同数", key: "contractCount", type: "int", width: 10 },
        { title: "异常条数", key: "abnormalCount", type: "int", width: 10 },
        { title: "异常占比(%)", key: "abnormalRate", type: "rate", width: 12 }
      ],
      rows: buildStatRows(stats)
    },
    {
      name: "渠道成本排行TOP10",
      columns: [
        { title: "排名", key: "rank", type: "int", width: 8 },
        { title: "渠道", key: "supplierName", type: "text", width: 22 },
        { title: "调用数", key: "totalCalls", type: "int", width: 12 },
        { title: "token", key: "totalTokens", type: "int", width: 16 },
        moneyColumn("应收", symbol, "totalSellAmount"),
        moneyColumn("成本", symbol, "totalCostAmount"),
        moneyColumn("毛利", symbol, "totalGrossProfit"),
        { title: "成本占比(%)", key: "costRate", type: "rate", width: 12 },
        { title: "毛利率(%)", key: "profitRate", type: "rate", width: 12 }
      ],
      rows: buildRankRows(rank)
    }
  ]
}

/** 文件名带账期 + 币种 + 导出时间戳，避免多次导出互相覆盖 */
export function buildReconcileFileName(billCycle, currency) {
  const stamp = parseTime(new Date(), "{y}{m}{d}{h}{i}{s}")
  return `渠道对账看板_${billCycle}_${normalizeCurrency(currency)}_${stamp}.xlsx`
}

/**
 * 导出看板当前账期 + 当前币种的全量数据
 * @param {object} board 看板接口返回的数据
 * @param {{ billCycle: string, currency: string }} params 当前筛选条件
 * @returns {Promise<string>} 实际下载的文件名
 */
export async function exportReconcileBoard(board, { billCycle, currency }) {
  const generatedAt = parseTime(new Date(), "{y}-{m}-{d} {h}:{i}:{s}")
  const fileName = buildReconcileFileName(billCycle, currency)
  await exportXlsx({ fileName, sheets: buildReconcileSheets(board, currency, generatedAt) })
  return fileName
}
