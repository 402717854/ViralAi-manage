<template>
  <div class="app-container">
    <el-row :gutter="10" class="mb8">
      <el-col :span="4">
        <el-date-picker
          v-model="billCycle"
          type="month"
          value-format="YYYY-MM"
          placeholder="账期"
          :clearable="false"
          style="width: 100%"
          @change="loadBoard"
        />
      </el-col>
      <el-col :span="3">
        <el-select v-model="currency" style="width: 100%" @change="loadBoard">
          <el-option v-for="item in CURRENCY_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-col>
      <el-col :span="2">
        <el-button type="primary" icon="Search" @click="loadBoard">查询</el-button>
      </el-col>
      <el-col :span="3">
        <el-button type="success" icon="Download" :loading="exporting" @click="handleExport">导出全量</el-button>
      </el-col>
      <el-col :span="12">
        <span class="board-tip">统计口径：按网关调用时间归属账期，金额只统计匹配成功的用量；汇总明细以「客户 + 渠道」为统计基准；人民币与美元分别统计，不做汇率折算</span>
      </el-col>
    </el-row>

    <el-row :gutter="12" v-loading="loading">
      <el-col :xs="12" :sm="8" :md="4" v-for="card in cards" :key="card.label">
        <div class="stat-card">
          <div class="stat-label">{{ card.label }}</div>
          <div class="stat-value" :class="card.cls">{{ card.value }}</div>
          <div class="stat-sub" v-if="card.sub">{{ card.sub }}</div>
        </div>
      </el-col>
    </el-row>

    <el-row :gutter="12" class="content-row">
      <el-col :span="16">
        <el-card shadow="never">
          <template #header>
            <div class="card-header">
              <span>客户 + 渠道对账汇总</span>
              <el-tag type="info" v-if="board.billCycle">账期 {{ board.billCycle }} · 共 {{ statRows.length }} 组</el-tag>
            </div>
          </template>
          <el-table :data="pagedStats" size="small" max-height="420">
            <el-table-column label="客户" prop="customerName" min-width="120" show-overflow-tooltip>
              <template #default="scope">{{ scope.row.customerName || "-" }}</template>
            </el-table-column>
            <el-table-column label="渠道" prop="supplierName" min-width="120" show-overflow-tooltip>
              <template #default="scope">{{ scope.row.supplierName || "-" }}</template>
            </el-table-column>
            <el-table-column label="调用数" prop="totalCalls" width="85" />
            <el-table-column label="token" prop="totalTokens" width="105" />
            <el-table-column label="应收" width="130" show-overflow-tooltip>
              <template #default="scope">{{ formatAmount(scope.row.totalSellAmount) }}</template>
            </el-table-column>
            <el-table-column label="成本" width="130" show-overflow-tooltip>
              <template #default="scope">{{ formatAmount(scope.row.totalCostAmount) }}</template>
            </el-table-column>
            <el-table-column label="毛利" width="130" show-overflow-tooltip>
              <template #default="scope">{{ formatAmount(scope.row.totalGrossProfit) }}</template>
            </el-table-column>
            <el-table-column label="毛利率" width="85">
              <template #default="scope">{{ formatRate(scope.row.profitRate) }}</template>
            </el-table-column>
            <el-table-column label="异常占比" width="90">
              <template #default="scope">
                <span :class="{ 'rate-warning': Number(scope.row.abnormalRate) > 0 }">
                  {{ formatRate(scope.row.abnormalRate) }}
                </span>
              </template>
            </el-table-column>
          </el-table>
          <pagination
            v-show="statRows.length > statPageSize"
            :total="statRows.length"
            v-model:page="statPage"
            v-model:limit="statPageSize"
            :auto-scroll="false"
            layout="total, prev, pager, next"
          />
        </el-card>
      </el-col>
      <el-col :span="8">
        <el-card shadow="never">
          <template #header>
            <div class="card-header">
              <span>渠道成本排行 TOP10</span>
              <el-tag type="warning" v-if="board.billCycle">按成本倒序</el-tag>
            </div>
          </template>
          <el-table :data="board.supplierCostRank || []" size="small" max-height="420">
            <el-table-column label="排名" type="index" width="60" />
            <el-table-column label="渠道" prop="supplierName" min-width="110" show-overflow-tooltip>
              <template #default="scope">{{ scope.row.supplierName || "-" }}</template>
            </el-table-column>
            <el-table-column label="成本" width="130" show-overflow-tooltip>
              <template #default="scope">{{ formatAmount(scope.row.totalCostAmount) }}</template>
            </el-table-column>
            <el-table-column label="成本占比" width="90">
              <template #default="scope">{{ formatRate(scope.row.costRate) }}</template>
            </el-table-column>
            <el-table-column label="毛利率" width="85">
              <template #default="scope">{{ formatRate(scope.row.profitRate) }}</template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup name="ReconcileBoard">
import { getUsageBoard } from "@/api/crm/usage"
import { parseTime } from "@/utils/ruoyi"
import { CURRENCY_OPTIONS, currencySymbol } from "@/utils/crmCurrency"
import { exportReconcileBoard } from "./exportBoard"

const { proxy } = getCurrentInstance()
const loading = ref(false)
const exporting = ref(false)
const board = ref({ customerSupplierStats: [], supplierCostRank: [] })
const billCycle = ref(parseTime(new Date(), "{y}-{m}"))
/** 看板币种：人民币/美元各自独立统计，禁止跨币种加总 */
const currency = ref("CNY")

/** 汇总表前端分页：客户 × 渠道组合数可能上百行，后端一次返回全量供合计与翻页 */
const statPage = ref(1)
const statPageSize = ref(10)
const statRows = computed(() => board.value.customerSupplierStats || [])
const pagedStats = computed(() => {
  const start = (statPage.value - 1) * statPageSize.value
  return statRows.value.slice(start, start + statPageSize.value)
})

const cards = computed(() => {
  const b = board.value || {}
  return [
    { label: "调用次数", value: formatNumber(b.totalCalls) },
    { label: "总 token", value: formatNumber(b.totalTokens) },
    { label: "应收总额", value: formatAmount(b.totalSellAmount), cls: "text-primary" },
    { label: "毛利总额", value: formatAmount(b.totalGrossProfit), sub: `毛利率 ${formatRate(b.profitRate)}`, cls: "text-success" },
    { label: "异常占比", value: formatRate(b.abnormalRate), sub: `异常 ${formatNumber(b.abnormalCount)} 条`, cls: "text-danger" },
    { label: "待处理差异", value: formatNumber(b.pendingDiffCount), sub: `账单 ${formatNumber(b.billCount)} 张` }
  ]
})

function formatNumber(value) {
  if (value === null || value === undefined) {
    return "0"
  }
  return Number(value).toLocaleString()
}

function formatAmount(value) {
  if (value === null || value === undefined || value === "") {
    return currencySymbol(currency.value) + "0.00000000"
  }
  return currencySymbol(currency.value) + Number(value).toFixed(8)
}

function formatRate(value) {
  if (value === null || value === undefined || value === "") {
    return "0.00%"
  }
  return Number(value).toFixed(2) + "%"
}

function loadBoard() {
  loading.value = true
  getUsageBoard(billCycle.value, currency.value).then(res => {
    board.value = res.data || { customerSupplierStats: [], supplierCostRank: [] }
    // 换账期后行数会变，回到第一页避免停留在空页
    statPage.value = 1
  }).finally(() => {
    loading.value = false
  })
}

/**
 * 导出全量数据：概览 + 客户渠道对账汇总 + 渠道成本排行，共 3 个 sheet。
 *
 * 前端导出说明：看板接口一次返回全量数据（汇总表只是前端分页、排行由后端截取 TOP10），
 * 所以导出直接取内存里的 board，既不受当前页码影响，也不必新增后端接口。
 */
async function handleExport() {
  if (loading.value) {
    proxy.$modal.msgWarning("看板数据还在加载，请稍候再导出")
    return
  }
  const stats = board.value.customerSupplierStats || []
  const rank = board.value.supplierCostRank || []
  if (!stats.length && !rank.length) {
    proxy.$modal.msgWarning("当前账期与币种下没有可导出的数据")
    return
  }
  exporting.value = true
  try {
    const fileName = await exportReconcileBoard(board.value, { billCycle: billCycle.value, currency: currency.value })
    proxy.$modal.msgSuccess(`已导出 ${stats.length} 组客户渠道汇总：${fileName}`)
  } catch (e) {
    console.error("[reconcile] 导出看板失败", e)
    proxy.$modal.msgError("导出失败，请稍后重试")
  } finally {
    exporting.value = false
  }
}

loadBoard()
</script>

<style scoped>
.board-tip {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 32px;
}

.stat-card {
  padding: 14px 16px;
  border-radius: 6px;
  background: var(--el-fill-color-blank);
  border: 1px solid var(--el-border-color-lighter);
  margin-bottom: 12px;
}

.stat-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.stat-value {
  margin-top: 6px;
  font-size: 20px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.stat-sub {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.text-primary {
  color: var(--el-color-primary);
}

.text-success {
  color: var(--el-color-success);
}

.text-danger {
  color: var(--el-color-danger);
}

.content-row {
  margin-top: 8px;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.rate-warning {
  color: var(--el-color-danger);
}
</style>
