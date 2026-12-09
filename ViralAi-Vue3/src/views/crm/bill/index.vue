<template>
  <div class="app-container">
    <el-form :model="queryParams" ref="queryRef" :inline="true" v-show="showSearch" label-width="80px">
      <el-form-item label="账单编号" prop="billNo">
        <el-input
          v-model="queryParams.billNo"
          placeholder="请输入账单编号"
          clearable
          style="width: 200px"
          @keyup.enter="handleQuery"
        />
      </el-form-item>
      <el-form-item label="合同编号" prop="contactNo">
        <el-input
          v-model="queryParams.contactNo"
          placeholder="请输入合同编号"
          clearable
          style="width: 200px"
          @keyup.enter="handleQuery"
        />
      </el-form-item>
      <el-form-item label="渠道" prop="supplierId">
        <el-select
          v-model="queryParams.supplierId"
          placeholder="请选择渠道"
          filterable
          clearable
          :loading="supplierLoading"
          style="width: 180px"
        >
          <el-option v-for="item in supplierOptions" :key="item.id" :label="item.name" :value="item.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="客户" prop="customerId">
        <el-select
          v-model="queryParams.customerId"
          placeholder="请选择客户"
          filterable
          clearable
          :loading="customerLoading"
          style="width: 180px"
        >
          <el-option v-for="item in customerOptions" :key="item.id" :label="item.name" :value="item.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="账期" prop="billCycle">
        <el-date-picker
          v-model="queryParams.billCycle"
          type="month"
          value-format="YYYY-MM"
          placeholder="请选择账期"
          clearable
          style="width: 160px"
        />
      </el-form-item>
      <el-form-item label="币种" prop="currency">
        <el-select v-model="queryParams.currency" placeholder="全部" clearable style="width: 120px">
          <el-option v-for="item in CURRENCY_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="账单状态" prop="statusList">
        <el-select
          v-model="queryParams.statusList"
          placeholder="请选择"
          multiple
          collapse-tags
          clearable
          style="width: 200px"
        >
          <el-option v-for="dict in crm_bill_status" :key="dict.value" :label="dict.label" :value="dict.value" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5">
        <el-button
          type="primary"
          plain
          icon="Plus"
          @click="openGenerate"
          v-hasPermi="['crm:bill:generate']"
        >生成账单</el-button>
      </el-col>
      <el-col :span="1.5">
        <el-button
          type="warning"
          plain
          icon="Download"
          @click="handleExport"
          v-hasPermi="['crm:bill:export']"
        >导出</el-button>
      </el-col>
      <right-toolbar v-model:showSearch="showSearch" @queryTable="getList"></right-toolbar>
    </el-row>

    <el-table v-loading="loading" :data="billList">
      <el-table-column label="账单编号" align="center" prop="billNo" min-width="200" fixed="left" show-overflow-tooltip>
        <template #default="scope">
          <el-link type="primary" :underline="false" @click="openDetail(scope.row)">{{ scope.row.billNo }}</el-link>
        </template>
      </el-table-column>
      <el-table-column label="合同编号" align="center" prop="contactNo" min-width="190" show-overflow-tooltip />
      <el-table-column label="客户" align="center" prop="customerName" min-width="130" show-overflow-tooltip />
      <el-table-column label="渠道" align="center" prop="supplierName" min-width="120" show-overflow-tooltip />
      <el-table-column label="账期" align="center" prop="billCycle" width="100" />
      <el-table-column label="币种" align="center" width="90">
        <template #default="scope">
          <el-tag :type="currencyTagType(scope.row.currency)" effect="plain" size="small">
            {{ currencyLabel(scope.row.currency) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="生成时间" align="center" prop="createTime" width="165">
        <template #default="scope">
          <span>{{ parseTime(scope.row.createTime, '{y}-{m}-{d} {h}:{i}') || "-" }}</span>
        </template>
      </el-table-column>
      <el-table-column label="总token" align="center" prop="totalTokens" width="120" />
      <el-table-column label="应收总额" align="center" width="150" show-overflow-tooltip>
        <template #default="scope">
          <span>{{ formatAmount(scope.row.totalSellAmount, scope.row.currency) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="总成本" align="center" width="150" show-overflow-tooltip>
        <template #default="scope">
          <span>{{ formatAmount(scope.row.totalCostAmount, scope.row.currency) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="总毛利" align="center" width="150" show-overflow-tooltip>
        <template #default="scope">
          <span>{{ formatAmount(scope.row.totalGrossProfit, scope.row.currency) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="账单状态" align="center" width="110">
        <template #default="scope">
          <dict-tag :options="crm_bill_status" :value="String(scope.row.billStatus)" />
        </template>
      </el-table-column>
      <el-table-column label="结算方式" align="center" width="110">
        <template #default="scope">
          <el-tag v-if="Number(scope.row.settleType) === 1" type="success">资金扣减</el-tag>
          <el-tag v-else-if="Number(scope.row.settleType) === 2" type="info">线下收款</el-tag>
          <span v-else>-</span>
        </template>
      </el-table-column>
      <el-table-column label="实结金额" align="center" width="150" show-overflow-tooltip>
        <template #default="scope">
          <span>{{ scope.row.settledAmount === null || scope.row.settledAmount === undefined ? "-" : formatAmount(scope.row.settledAmount, scope.row.currency) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="待处理差异" align="center" width="110">
        <template #default="scope">
          <el-tag v-if="scope.row.pendingDiffCount > 0" type="danger"> {{ scope.row.pendingDiffCount }} 条 </el-tag>
          <span v-else>-</span>
        </template>
      </el-table-column>
      <el-table-column label="复核人" align="center" prop="auditorName" width="110" />
      <el-table-column label="复核时间" align="center" prop="auditTime" width="165">
        <template #default="scope">
          <span>{{ parseTime(scope.row.auditTime, '{y}-{m}-{d} {h}:{i}') || "-" }}</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" align="center" width="330" fixed="right">
        <template #default="scope">
          <el-button link type="primary" icon="View" @click="openDetail(scope.row)">详情</el-button>
          <el-button link type="primary" icon="Tickets" @click="openSubBills(scope.row)">子账单</el-button>
          <el-button
            v-if="canAudit(scope.row)"
            link
            type="warning"
            icon="Stamp"
            @click="openAudit(scope.row)"
            v-hasPermi="['crm:bill:audit']"
          >复核</el-button>
          <el-button
            v-if="canSettle(scope.row)"
            link
            type="success"
            icon="Money"
            @click="openSettle(scope.row)"
            v-hasPermi="['crm:bill:settle']"
          >结算</el-button>
          <el-button
            v-if="canCancelSettle(scope.row)"
            link
            type="danger"
            icon="RefreshLeft"
            @click="handleCancelSettle(scope.row)"
            v-hasPermi="['crm:bill:settle-cancel']"
          >撤销结算</el-button>
        </template>
      </el-table-column>
    </el-table>

    <pagination
      v-show="total > 0"
      :total="total"
      v-model:page="queryParams.pageNum"
      v-model:limit="queryParams.pageSize"
      @pagination="getList"
    />

    <!-- 生成账单 -->
    <el-dialog title="生成对账账单" v-model="generateOpen" width="560px" append-to-body>
      <el-form :model="generateForm" :rules="generateRules" ref="generateRef" label-width="90px">
        <el-form-item label="渠道" prop="supplierId">
          <el-select v-model="generateForm.supplierId" placeholder="请选择渠道" filterable style="width: 100%">
            <el-option v-for="item in supplierOptions" :key="item.id" :label="item.name" :value="item.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="账期" prop="billCycle">
          <el-date-picker
            v-model="generateForm.billCycle"
            type="month"
            value-format="YYYY-MM"
            placeholder="请选择账期"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="generateForm.remark" type="textarea" :rows="2" maxlength="200" show-word-limit />
        </el-form-item>
        <el-alert
          type="info"
          :closable="false"
          show-icon
          title="按合同分组汇总该渠道该账期的待入账用量；已入账的用量不会重复归集，同账期若仍有未入账用量会生成补充账单。"
        />
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" @click="submitGenerate" :loading="generateSubmitting">生 成</el-button>
          <el-button @click="generateOpen = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 账单复核 -->
    <el-dialog title="账单复核" v-model="auditOpen" width="540px" append-to-body>
      <el-form :model="auditForm" :rules="auditRules" ref="auditRef" label-width="90px">
        <el-form-item label="账单编号">
          <span class="plain-text">{{ auditForm.billNo }}</span>
        </el-form-item>
        <el-form-item label="复核结果" prop="billStatus">
          <el-radio-group v-model="auditForm.billStatus">
            <el-radio :value="2">确认</el-radio>
            <el-radio :value="4">差异挂起</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="复核意见" prop="remark">
          <el-input
            v-model="auditForm.remark"
            type="textarea"
            :rows="3"
            maxlength="480"
            show-word-limit
            placeholder="差异挂起时请说明原因"
          />
        </el-form-item>
        <el-alert
          v-if="auditForm.pendingDiffCount > 0"
          type="warning"
          :closable="false"
          show-icon
          :title="`该账期存在 ${auditForm.pendingDiffCount} 条待处理差异，确认前请先到「差异处理」中处理完毕`"
        />
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" @click="submitAudit" :loading="auditSubmitting">确 定</el-button>
          <el-button @click="auditOpen = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 账单结算 -->
    <el-dialog title="结算确认" v-model="settleOpen" width="560px" append-to-body>
      <el-form :model="settleForm" ref="settleRef" label-width="100px">
        <el-form-item label="账单编号">
          <span class="plain-text">{{ settleForm.billNo }}</span>
        </el-form-item>
        <el-form-item label="客户">
          <span class="plain-text">{{ settleForm.customerName }}</span>
        </el-form-item>
        <el-form-item label="账单币种">
          <el-tag :type="currencyTagType(settleForm.currency)" effect="plain">{{ currencyLabel(settleForm.currency) }}</el-tag>
          <span class="form-tip-inline">结算仅扣减该客户的{{ currencyLabel(settleForm.currency) }}账户，不做汇率折算</span>
        </el-form-item>
        <el-form-item label="应付金额">
          <span class="amount-strong">{{ formatAmount(settleForm.billAmount, settleForm.currency) }}</span>
        </el-form-item>
        <el-form-item label="实结金额">
          <el-input v-model="settleForm.settledAmount" placeholder="默认等于应付金额，可调整" style="width: 100%" />
        </el-form-item>
        <el-form-item label="结算方式">
          <el-radio-group v-model="settleForm.settleType" @change="onSettleTypeChange">
            <el-radio :value="1">资金扣减</el-radio>
            <el-radio :value="2">线下收款</el-radio>
          </el-radio-group>
        </el-form-item>

        <template v-if="settleForm.settleType === 1">
          <el-form-item :label="`${currencyLabel(settleForm.currency)}可用余额`">
            <span class="amount-strong" :class="{ 'text-danger': settleInsufficient }">
              {{ formatAmount(settleForm.balance, settleForm.currency) }}
            </span>
          </el-form-item>
          <el-form-item label="结算后余额">
            <span :class="settleInsufficient ? 'text-danger' : 'text-success'">
              {{ settleAfterBalance }}
            </span>
          </el-form-item>
          <el-alert
            v-if="settleInsufficient"
            type="error"
            :closable="false"
            show-icon
            :title="`${currencyLabel(settleForm.currency)}账户可用余额不足，差额 ${settleDiff}`"
            description="可切换为「线下收款」完成结算，或先到「客户资金」为该客户充值对应币种账户（不支持跨币种抵扣）"
          />
        </template>
        <template v-else>
          <el-form-item label="收款方式">
            <el-input v-model="settleForm.payType" placeholder="如：银行转账 / 现金" maxlength="64" />
          </el-form-item>
          <el-form-item label="凭证号">
            <el-input v-model="settleForm.payVoucher" placeholder="线下收款凭证号 / 银行流水号" maxlength="128" />
          </el-form-item>
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="线下收款只登记结算结果，不会扣减客户账户余额"
          />
        </template>

        <el-form-item label="备注" style="margin-top: 8px">
          <el-input v-model="settleForm.remark" type="textarea" :rows="2" maxlength="480" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button
            type="primary"
            :loading="settleSubmitting"
            :disabled="settleForm.settleType === 1 && settleInsufficient"
            @click="submitSettle"
          >确认结算</el-button>
          <el-button @click="settleOpen = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 账单详情 -->
    <el-drawer v-model="detailOpen" title="账单详情" size="60%" append-to-body>
      <div v-if="detail.bill" v-loading="detailLoading">
        <el-descriptions :column="3" border size="small">
          <el-descriptions-item label="账单编号">{{ detail.bill.billNo }}</el-descriptions-item>
          <el-descriptions-item label="账期">{{ detail.bill.billCycle }}</el-descriptions-item>
          <el-descriptions-item label="账单币种">
            <el-tag :type="currencyTagType(detail.bill.currency)" effect="plain" size="small">
              {{ currencyLabel(detail.bill.currency) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="账单状态">
            <dict-tag :options="crm_bill_status" :value="String(detail.bill.billStatus)" />
          </el-descriptions-item>
          <el-descriptions-item label="合同编号">{{ detail.bill.contactNo }}</el-descriptions-item>
          <el-descriptions-item label="客户">{{ detail.bill.customerName }}</el-descriptions-item>
          <el-descriptions-item label="渠道">{{ detail.bill.supplierName }}</el-descriptions-item>
          <el-descriptions-item label="总token">{{ detail.bill.totalTokens }}</el-descriptions-item>
          <el-descriptions-item label="原始消耗">
            {{ formatAmount(detail.bill.totalOriginalFees, detail.bill.currency) }}
          </el-descriptions-item>
          <el-descriptions-item label="应收总额">{{ formatAmount(detail.bill.totalSellAmount, detail.bill.currency) }}</el-descriptions-item>
          <el-descriptions-item label="总成本">{{ formatAmount(detail.bill.totalCostAmount, detail.bill.currency) }}</el-descriptions-item>
          <el-descriptions-item label="总毛利">{{ formatAmount(detail.bill.totalGrossProfit, detail.bill.currency) }}</el-descriptions-item>
          <el-descriptions-item label="实际折扣">
            <span v-if="feeRatio(detail.bill.totalSellAmount, detail.bill.totalOriginalFees) !== null">
              应收 ≈ ×{{ feeRatio(detail.bill.totalSellAmount, detail.bill.totalOriginalFees) }}
            </span>
            <span v-else class="text-muted">原始消耗为 0，无法反算</span>
            <span
              v-if="feeRatio(detail.bill.totalCostAmount, detail.bill.totalOriginalFees) !== null"
              class="ratio-split"
            >
              成本 ≈ ×{{ feeRatio(detail.bill.totalCostAmount, detail.bill.totalOriginalFees) }}
            </span>
          </el-descriptions-item>
          <el-descriptions-item label="复核人">{{ detail.bill.auditorName || "-" }}</el-descriptions-item>
          <el-descriptions-item label="复核时间">
            {{ parseTime(detail.bill.auditTime, '{y}-{m}-{d} {h}:{i}') || "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="生成时间">
            {{ parseTime(detail.bill.createTime, '{y}-{m}-{d} {h}:{i}') || "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="结算方式">
            <el-tag v-if="Number(detail.bill.settleType) === 1" type="success">资金扣减</el-tag>
            <el-tag v-else-if="Number(detail.bill.settleType) === 2" type="info">线下收款</el-tag>
            <span v-else>-</span>
          </el-descriptions-item>
          <el-descriptions-item label="实结金额">
            {{ detail.bill.settledAmount === null || detail.bill.settledAmount === undefined ? "-" : formatAmount(detail.bill.settledAmount, detail.bill.currency) }}
          </el-descriptions-item>
          <el-descriptions-item label="结算时间">
            {{ parseTime(detail.bill.settleTime, '{y}-{m}-{d} {h}:{i}') || "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="备注" :span="3">{{ detail.bill.remark || "-" }}</el-descriptions-item>
        </el-descriptions>

        <el-tabs v-model="detailTab" class="detail-tabs">
          <el-tab-pane :label="`用量明细（${detail.usageCount || 0}）`" name="usages">
            <el-table v-loading="usageLoading" :data="usageRows" size="small" max-height="420">
              <el-table-column label="流水号" prop="callNo" min-width="220" show-overflow-tooltip />
              <el-table-column label="模型编码" prop="productCode" min-width="140" show-overflow-tooltip />
              <el-table-column label="token" prop="totalTokens" width="100" />
              <el-table-column label="应收" width="150" show-overflow-tooltip>
                <template #default="scope">{{ formatAmount(scope.row.sellAmount, detail.bill.currency) }}</template>
              </el-table-column>
              <el-table-column label="成本" width="150" show-overflow-tooltip>
                <template #default="scope">{{ formatAmount(scope.row.costAmount, detail.bill.currency) }}</template>
              </el-table-column>
              <el-table-column label="毛利" width="150" show-overflow-tooltip>
                <template #default="scope">{{ formatAmount(scope.row.grossProfit, detail.bill.currency) }}</template>
              </el-table-column>
              <el-table-column label="调用时间" width="160">
                <template #default="scope">{{ parseTime(scope.row.callTime, '{y}-{m}-{d} {h}:{i}') }}</template>
              </el-table-column>
            </el-table>
            <pagination
              v-show="usageTotal > 0"
              :total="usageTotal"
              v-model:page="usageQuery.pageNum"
              v-model:limit="usageQuery.pageSize"
              @pagination="loadUsages"
            />
          </el-tab-pane>
          <el-tab-pane :label="`对账差异（${(detail.diffs || []).length}）`" name="diffs">
            <el-table :data="detail.diffs" size="small" max-height="420">
              <el-table-column label="差异类型" width="110">
                <template #default="scope">
                  <dict-tag :options="crm_bill_diff_type" :value="String(scope.row.diffType)" />
                </template>
              </el-table-column>
              <el-table-column label="描述" prop="diffDesc" min-width="240" show-overflow-tooltip />
              <el-table-column label="流水号" prop="callNo" min-width="200" show-overflow-tooltip />
              <el-table-column label="处理状态" width="100">
                <template #default="scope">
                  <dict-tag :options="crm_bill_diff_handle" :value="String(scope.row.handleStatus)" />
                </template>
              </el-table-column>
            </el-table>
          </el-tab-pane>
        </el-tabs>
      </div>
    </el-drawer>
  </div>
</template>

<script setup name="Bill">
import {
  listBill,
  getBill,
  listBillUsages,
  generateBill,
  auditBill,
  settleBill,
  cancelBillSettle,
  getSettlePreview
} from "@/api/crm/bill"
import { getSupplierOptions } from "@/api/crm/supplier"
import { getCustomerOptions } from "@/api/crm/customer"
import { parseTime } from "@/utils/ruoyi"
import { CURRENCY_OPTIONS, currencyLabel, currencySymbol, currencyTagType } from "@/utils/crmCurrency"

const { proxy } = getCurrentInstance()
const route = useRoute()
const router = useRouter()
const { crm_bill_status, crm_bill_diff_type, crm_bill_diff_handle } = proxy.useDict(
  "crm_bill_status",
  "crm_bill_diff_type",
  "crm_bill_diff_handle"
)

const billList = ref([])
const loading = ref(false)
const showSearch = ref(true)
const total = ref(0)
const supplierOptions = ref([])
const supplierLoading = ref(false)
const customerOptions = ref([])
const customerLoading = ref(false)

const queryParams = ref({
  pageNum: 1,
  pageSize: 10,
  billNo: undefined,
  contactNo: undefined,
  supplierId: undefined,
  customerId: undefined,
  billCycle: undefined,
  currency: undefined,
  statusList: []
})

/**
 * 首页待办下钻：URL 携带 billStatus 时预置状态筛选。
 * 只在初始化时读取一次，避免影响页面内的后续操作。
 */
const initBillStatus = Number(proxy.$route.query.billStatus)
if (initBillStatus) {
  queryParams.value.statusList = [initBillStatus]
}

/** 账单状态常量，与后端 ContractBillStatusEnum 一致 */
const BILL_STATUS = {
  WAIT_AUDIT: 1,
  CONFIRMED: 2,
  SETTLED: 3,
  DIFF_HANG: 4
}

/**
 * 金额展示：多币种下必须带币种符号，第二个参数缺省时保持旧的纯数字格式，
 * 避免影响未改造的调用点。
 */
function formatAmount(value, currency) {
  if (value === null || value === undefined || value === "") {
    return "-"
  }
  const text = Number(value).toFixed(8)
  return currency ? currencySymbol(currency) + text : text
}

/**
 * 折扣反算：金额 ÷ 原始消耗（total_fees），保留 4 位
 *
 * 原始消耗为 0 或缺失时返回 null——历史流水可能未上报 total_fees，
 * 此时展示 0 会误导为「折扣为 0」，必须显式区分「算不出来」与「结果为零」。
 */
function feeRatio(amount, fees) {
  const feeValue = Number(fees)
  const amountValue = Number(amount)
  if (!feeValue || Number.isNaN(feeValue) || Number.isNaN(amountValue)) {
    return null
  }
  return (amountValue / feeValue).toFixed(4)
}

function canAudit(row) {
  const status = Number(row.billStatus)
  return status === BILL_STATUS.WAIT_AUDIT || status === BILL_STATUS.DIFF_HANG
}

function canSettle(row) {
  return Number(row.billStatus) === BILL_STATUS.CONFIRMED
}

function canCancelSettle(row) {
  return Number(row.billStatus) === BILL_STATUS.SETTLED
}

function buildQuery() {
  const { statusList, ...rest } = queryParams.value
  const query = { ...rest, params: {} }
  if (Array.isArray(statusList) && statusList.length) {
    query.params.statusList = statusList.join(",")
  }
  return query
}

function getList() {
  loading.value = true
  listBill(buildQuery()).then(res => {
    billList.value = res.rows || []
    total.value = res.total || 0
  }).finally(() => {
    loading.value = false
  })
}

function handleQuery() {
  queryParams.value.pageNum = 1
  getList()
}

function resetQuery() {
  queryParams.value = {
    pageNum: 1,
    pageSize: 10,
    billNo: undefined,
    contactNo: undefined,
    supplierId: undefined,
    customerId: undefined,
    billCycle: undefined,
    currency: undefined,
    statusList: []
  }
  getList()
}

/** 生成账单 */
const generateOpen = ref(false)
const generateSubmitting = ref(false)
const generateRef = ref()
const generateForm = ref({
  supplierId: undefined,
  billCycle: undefined,
  remark: ""
})

const generateRules = {
  supplierId: [{ required: true, message: "请选择渠道", trigger: "change" }],
  billCycle: [{ required: true, message: "请选择账期", trigger: "change" }]
}

function openGenerate() {
  const now = new Date()
  now.setMonth(now.getMonth() - 1)
  generateForm.value = {
    supplierId: undefined,
    billCycle: parseTime(now, "{y}-{m}"),
    remark: ""
  }
  generateOpen.value = true
  nextTick(() => generateRef.value && generateRef.value.clearValidate())
}

function submitGenerate() {
  generateRef.value.validate(valid => {
    if (!valid) {
      return
    }
    generateSubmitting.value = true
    generateBill({ ...generateForm.value }).then(res => {
      const r = res.data || {}
      const warnings = Array.isArray(r.warnings) ? r.warnings : []
      if (Number(r.billCount) === 0) {
        proxy.$modal.msgWarning(
          `账期 ${r.billCycle || ""} 无可生成账单：该渠道没有待入账的成功用量，请先完成对账`
        )
      } else {
        proxy.$modal.msgSuccess(
          `生成 ${r.billCount} 张账单，归集用量 ${r.usageCount} 条，应收合计 ${formatAmount(r.totalSellAmount, r.currency)}`
        )
      }
      // 合同币种与渠道币种不一致的合同会被跳过，必须显式提示，否则财务会误以为漏单
      if (warnings.length) {
        proxy.$alert(warnings.join("\n"), `有 ${r.currencyMismatchCount || warnings.length} 个合同因币种不一致未生成账单`, {
          type: "warning"
        })
      }
      generateOpen.value = false
      getList()
    }).finally(() => {
      generateSubmitting.value = false
    })
  })
}

/** 复核 */
const auditOpen = ref(false)
const auditSubmitting = ref(false)
const auditRef = ref()
const auditForm = ref({
  billId: undefined,
  billNo: "",
  billStatus: 2,
  remark: "",
  pendingDiffCount: 0
})

const auditRules = {
  billStatus: [{ required: true, message: "请选择复核结果", trigger: "change" }],
  remark: [
    {
      validator: (rule, value, callback) => {
        if (Number(auditForm.value.billStatus) === 4 && !String(value || "").trim()) {
          callback(new Error("差异挂起时必须填写说明"))
          return
        }
        callback()
      },
      trigger: "blur"
    }
  ]
}

function openAudit(row) {
  auditForm.value = {
    billId: row.id,
    billNo: row.billNo,
    billStatus: 2,
    remark: "",
    pendingDiffCount: row.pendingDiffCount || 0
  }
  auditOpen.value = true
  nextTick(() => auditRef.value && auditRef.value.clearValidate())
}

function submitAudit() {
  auditRef.value.validate(valid => {
    if (!valid) {
      return
    }
    auditSubmitting.value = true
    auditBill({
      billId: auditForm.value.billId,
      billStatus: auditForm.value.billStatus,
      remark: String(auditForm.value.remark || "").trim()
    }).then(() => {
      proxy.$modal.msgSuccess(Number(auditForm.value.billStatus) === 2 ? "账单已确认" : "账单已标记差异挂起")
      auditOpen.value = false
      getList()
    }).finally(() => {
      auditSubmitting.value = false
    })
  })
}

/** 结算 */
const settleOpen = ref(false)
const settleSubmitting = ref(false)
const settleRef = ref()
const settleForm = ref({})

/** 结算后余额 = 可用余额 - 实结金额（负数账单则是加回） */
const settleAfterBalance = computed(() => {
  const balance = Number(settleForm.value.balance || 0)
  const amount = Number(settleForm.value.settledAmount || 0)
  return formatAmount(balance - amount, settleForm.value.currency)
})

/** 余额是否不足：仅资金扣减且实结为正时需要判断 */
const settleInsufficient = computed(() => {
  if (Number(settleForm.value.settleType) !== 1) {
    return false
  }
  const amount = Number(settleForm.value.settledAmount || 0)
  if (amount <= 0) {
    return false
  }
  return amount - Number(settleForm.value.balance || 0) > 0
})

const settleDiff = computed(() =>
  formatAmount(
    Number(settleForm.value.settledAmount || 0) - Number(settleForm.value.balance || 0),
    settleForm.value.currency
  )
)

/** 打开结算弹窗：先取客户对应币种账户的可用余额，做扣款预演 */
function openSettle(row) {
  settleForm.value = {
    billId: row.id,
    billNo: row.billNo,
    customerName: row.customerName,
    currency: row.currency,
    billAmount: row.totalSellAmount,
    settledAmount: row.totalSellAmount,
    settleType: 1,
    balance: 0,
    payType: undefined,
    payVoucher: undefined,
    remark: undefined
  }
  settleOpen.value = true
  getSettlePreview(row.id).then(res => {
    const preview = res.data || {}
    if (preview.customerName) {
      settleForm.value.customerName = preview.customerName
    }
    // 预览返回的币种即账单币种，余额为该币种账户余额，禁止跨币种
    if (preview.currency) {
      settleForm.value.currency = preview.currency
    }
    if (preview.billAmount !== undefined && preview.billAmount !== null) {
      settleForm.value.billAmount = preview.billAmount
      settleForm.value.settledAmount = preview.billAmount
    }
    settleForm.value.balance = preview.availableBalance === undefined || preview.availableBalance === null
      ? 0
      : preview.availableBalance
  }).catch(() => {
    // 预览失败不阻断结算流程，按 0 余额展示，由后端最终校验兜底
  })
}

function onSettleTypeChange() {
  // 线下收款不校验余额，这里只做提示刷新
}

function submitSettle() {
  const amount = Number(settleForm.value.settledAmount)
  if (settleForm.value.settledAmount === "" || Number.isNaN(amount)) {
    proxy.$modal.msgWarning("请输入实结金额")
    return
  }
  if (Number(settleForm.value.settleType) === 1 && amount > 0 && amount - Number(settleForm.value.balance) > 0) {
    proxy.$modal.msgWarning(`${currencyLabel(settleForm.value.currency)}账户可用余额不足，请切换为线下收款或先充值该币种账户`)
    return
  }
  settleSubmitting.value = true
  settleBill(settleForm.value.billId, {
    settleType: Number(settleForm.value.settleType),
    settledAmount: settleForm.value.settledAmount,
    payType: settleForm.value.payType,
    payVoucher: settleForm.value.payVoucher,
    remark: settleForm.value.remark
  }).then(res => {
    const result = res.data || {}
    const currency = result.currency || settleForm.value.currency
    if (result.balanceAfter !== undefined && result.balanceAfter !== null) {
      proxy.$modal.msgSuccess(
        `结算完成，扣款 ${formatAmount(result.deductAmount, currency)}，${currencyLabel(currency)}账户余额 ${formatAmount(result.balanceAfter, currency)}`
      )
    } else {
      proxy.$modal.msgSuccess("结算完成（线下收款，未扣减余额）")
    }
    settleOpen.value = false
    getList()
  }).finally(() => {
    settleSubmitting.value = false
  })
}

/** 结算撤销 */
function handleCancelSettle(row) {
  proxy.$modal.prompt(
    `撤销账单【${row.billNo}】的结算？撤销后将红冲资金流水、余额退回客户账户。请在下方填写撤销原因。`
  ).then(({ value }) => {
    return cancelBillSettle(row.id, value)
  }).then(() => {
    proxy.$modal.msgSuccess("结算已撤销，余额已退回")
    getList()
  }).catch(() => {})
}

/** 详情 */
const detailOpen = ref(false)
const detailLoading = ref(false)
const detailTab = ref("usages")
const detail = ref({ bill: null, usageCount: 0, diffs: [] })
/** 当前查看的账单ID，供用量明细分页复用 */
const currentBillId = ref(null)

/** 用量明细分页状态：单个账单可能归集整月流水，必须服务端分页 */
const usageRows = ref([])
const usageTotal = ref(0)
const usageLoading = ref(false)
const usageQuery = ref({ pageNum: 1, pageSize: 20 })

/** 打开子账单二级页面：路径由当前列表路由推导，兼容菜单父级路径差异 */
function openSubBills(row) {
  const base = route.path.replace(/\/+$/, "")
  router.push({ path: base + "/sub", query: { billId: row.id } })
}

function openDetail(row) {
  currentBillId.value = row.id
  detail.value = { bill: null, usageCount: 0, diffs: [] }
  usageRows.value = []
  usageTotal.value = 0
  usageQuery.value.pageNum = 1
  detailLoad(row.id)
  loadUsages()
  detailOpen.value = true
}

function detailLoad(id) {
  detailLoading.value = true
  getBill(id).then(res => {
    const data = res.data || {}
    detail.value = {
      bill: data.bill,
      usageCount: data.usageCount || 0,
      diffs: data.diffs || []
    }
    detailTab.value = "usages"
  }).finally(() => {
    detailLoading.value = false
  })
}

/** 加载当前账单的用量明细（分页） */
function loadUsages() {
  if (!currentBillId.value) return
  usageLoading.value = true
  listBillUsages(currentBillId.value, usageQuery.value).then(res => {
    usageRows.value = res.rows || []
    usageTotal.value = res.total || 0
  }).finally(() => {
    usageLoading.value = false
  })
}

function handleExport() {
  proxy.download("crm/bill/export", buildQuery(), `对账账单_${new Date().getTime()}.xlsx`)
}

function loadSupplierOptions() {
  supplierLoading.value = true
  getSupplierOptions().then(res => {
    supplierOptions.value = res.data || []
  }).finally(() => {
    supplierLoading.value = false
  })
}

function loadCustomerOptions() {
  customerLoading.value = true
  getCustomerOptions().then(res => {
    customerOptions.value = res.data || []
  }).finally(() => {
    customerLoading.value = false
  })
}

loadSupplierOptions()
loadCustomerOptions()
getList()
</script>

<style scoped>
.plain-text {
  color: var(--el-text-color-regular);
}

.amount-strong {
  font-weight: 600;
}

.text-danger {
  color: var(--el-color-danger);
  font-weight: 600;
}

.text-success {
  color: var(--el-color-success);
  font-weight: 600;
}

.form-tip-inline {
  margin-left: 8px;
  font-size: 12px;
  color: var(--el-text-color-placeholder);
}

.detail-tabs {
  margin-top: 16px;
}

/* 折扣反算的辅助文字：弱化显示，避免与金额主值争夺视觉焦点 */
.text-muted {
  color: var(--el-text-color-placeholder);
  font-size: 12px;
}

.ratio-split {
  margin-left: 10px;
  padding-left: 10px;
  border-left: 1px solid var(--el-border-color-lighter);
}
</style>
