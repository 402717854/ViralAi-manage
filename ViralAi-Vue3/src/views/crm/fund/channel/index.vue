<template>
  <div class="app-container channel-fund">
    <!-- 顶部汇总：按币种分别统计，禁止跨币种合计 -->
    <div class="summary-head">
      <span class="summary-title">渠道预付款概览</span>
      <el-radio-group v-model="summaryCurrency" size="small" @change="getSummary">
        <el-radio-button v-for="item in CURRENCY_OPTIONS" :key="item.value" :value="item.value">
          {{ item.label }}账户
        </el-radio-button>
      </el-radio-group>
    </div>
    <el-row :gutter="12" class="summary-row">
      <el-col :span="6">
        <div class="summary-card">
          <span class="summary-label">{{ currencyLabel(summaryCurrency) }}渠道账户数</span>
          <span class="summary-value">{{ summary.supplierCount || 0 }}</span>
          <span class="summary-sub">已开户渠道，未开户渠道在列表中按 0 余额显示</span>
        </div>
      </el-col>
      <el-col :span="6">
        <div class="summary-card">
          <span class="summary-label">{{ currencyLabel(summaryCurrency) }}预付款余额</span>
          <span class="summary-value c-primary" :title="full(summary.totalBalance)">
            {{ moneyC(summary.totalBalance, summaryCurrency) }}
          </span>
          <span class="summary-sub">仅统计{{ currencyLabel(summaryCurrency) }}账户，不含其他币种</span>
        </div>
      </el-col>
      <el-col :span="6">
        <div class="summary-card">
          <span class="summary-label">本月付款</span>
          <span class="summary-value c-success">{{ moneyC(summary.monthRecharge, summaryCurrency) }}</span>
          <span class="summary-sub">已审核入账的{{ currencyLabel(summaryCurrency) }}付款</span>
        </div>
      </el-col>
      <el-col :span="6">
        <div class="summary-card">
          <span class="summary-label">本月成本扣减</span>
          <span class="summary-value c-danger">{{ moneyC(summary.monthDeduct, summaryCurrency) }}</span>
          <span class="summary-sub">待审核付款 {{ summary.pendingRechargeCount || 0 }} 笔</span>
        </div>
      </el-col>
    </el-row>

    <el-tabs v-model="activeSub" @tab-change="onSubChange">
      <!-- 渠道账户 -->
      <el-tab-pane label="渠道账户" name="account">
        <el-form :model="accountQuery" :inline="true" label-width="80px">
          <el-form-item label="渠道名称">
            <el-input
              v-model="accountQuery.supplierName"
              placeholder="请输入渠道名称"
              clearable
              style="width: 180px"
              @keyup.enter="handleAccountQuery"
            />
          </el-form-item>
          <el-form-item label="渠道编码">
            <el-input
              v-model="accountQuery.supplierCode"
              placeholder="如 QD001"
              clearable
              style="width: 140px"
              @keyup.enter="handleAccountQuery"
            />
          </el-form-item>
          <el-form-item label="账户币种">
            <el-select v-model="accountQuery.currency" placeholder="全部" clearable style="width: 130px">
              <el-option v-for="item in CURRENCY_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
          </el-form-item>
          <el-form-item label="余额">
            <el-select v-model="accountQuery.hasBalance" placeholder="全部" clearable style="width: 130px">
              <el-option label="有余额" :value="1" />
              <el-option label="零余额" :value="0" />
            </el-select>
          </el-form-item>
          <el-form-item>
            <el-button type="primary" icon="Search" @click="handleAccountQuery">搜索</el-button>
            <el-button icon="Refresh" @click="resetAccountQuery">重置</el-button>
          </el-form-item>
        </el-form>

        <el-row :gutter="10" class="mb8">
          <el-col :span="1.5">
            <el-button type="primary" plain icon="Plus" @click="openRecharge(null)" v-hasPermi="['crm:fund:supplier:recharge']">
              付款登记
            </el-button>
          </el-col>
          <el-col :span="1.5">
            <el-button plain icon="Refresh" @click="loadAll">刷新</el-button>
          </el-col>
          <el-col :span="1.5">
            <el-button plain icon="CircleCheck" @click="handleCheckFund">账实校验</el-button>
          </el-col>
        </el-row>

        <el-table v-loading="accountLoading" :data="accountList">
          <el-table-column label="渠道名称" min-width="200" fixed="left" show-overflow-tooltip>
            <template #default="scope">
              <el-link type="primary" :underline="false" @click="openDetail(scope.row)">{{ scope.row.supplierName }}</el-link>
              <el-tag v-if="Number(scope.row.supplierStatus) === 0" type="info" size="small" class="ml4">已停用</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="渠道编码" prop="supplierCode" width="120" show-overflow-tooltip>
            <template #default="scope">{{ scope.row.supplierCode || "-" }}</template>
          </el-table-column>
          <el-table-column label="账户币种" align="center" width="100">
            <template #default="scope">
              <el-tag :type="currencyTagType(scope.row.currency)" effect="plain" size="small">
                {{ currencyLabel(scope.row.currency) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="负责人" prop="ownerName" width="110" show-overflow-tooltip>
            <template #default="scope">{{ scope.row.ownerName || "-" }}</template>
          </el-table-column>
          <el-table-column label="可用余额" align="right" width="150">
            <template #default="scope">
              <span class="amount-strong" :title="full(scope.row.balance)">{{ moneyC(scope.row.balance, scope.row.currency) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="累计付款" align="right" width="140">
            <template #default="scope">
              <span :title="full(scope.row.totalRecharge)">{{ moneyC(scope.row.totalRecharge, scope.row.currency) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="累计成本扣减" align="right" width="150">
            <template #default="scope">
              <span :title="full(scope.row.totalDeduct)">{{ moneyC(scope.row.totalDeduct, scope.row.currency) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="累计退回" align="right" width="140">
            <template #default="scope">
              <span :title="full(scope.row.totalRefund)">{{ moneyC(scope.row.totalRefund, scope.row.currency) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="最近变动" align="center" width="165">
            <template #default="scope">
              <span>{{ parseTime(scope.row.lastFlowTime, '{y}-{m}-{d} {h}:{i}') || "-" }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" align="center" width="240" fixed="right">
            <template #default="scope">
              <el-button link type="primary" icon="View" @click="openDetail(scope.row)">流水</el-button>
              <el-button
                link
                type="primary"
                icon="Plus"
                :disabled="Number(scope.row.supplierStatus) === 0"
                @click="openRecharge(scope.row)"
                v-hasPermi="['crm:fund:supplier:recharge']"
              >付款</el-button>
              <el-button
                link
                type="warning"
                icon="RefreshLeft"
                @click="openRefund(scope.row)"
                v-hasPermi="['crm:fund:supplier:refund']"
              >退回</el-button>
              <el-button
                link
                type="info"
                icon="EditPen"
                @click="openAdjust(scope.row)"
                v-hasPermi="['crm:fund:supplier:adjust']"
              >调账</el-button>
            </template>
          </el-table-column>
        </el-table>

        <pagination
          v-show="accountTotal > 0"
          :total="accountTotal"
          v-model:page="accountQuery.pageNum"
          v-model:limit="accountQuery.pageSize"
          @pagination="getAccounts"
        />
      </el-tab-pane>

      <!-- 付款单 -->
      <el-tab-pane label="付款单" name="recharge" lazy>
        <el-form :model="rechargeQuery" :inline="true" label-width="80px">
          <el-form-item label="渠道名称">
            <el-input
              v-model="rechargeQuery.supplierName"
              placeholder="请输入渠道名称"
              clearable
              style="width: 180px"
              @keyup.enter="handleRechargeQuery"
            />
          </el-form-item>
          <el-form-item label="币种">
            <el-select v-model="rechargeQuery.currency" placeholder="全部" clearable style="width: 120px">
              <el-option v-for="item in CURRENCY_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
          </el-form-item>
          <el-form-item label="状态">
            <el-select v-model="rechargeQuery.status" placeholder="全部" clearable style="width: 140px">
              <el-option label="待审核" :value="0" />
              <el-option label="已入账" :value="1" />
              <el-option label="已驳回" :value="2" />
            </el-select>
          </el-form-item>
          <el-form-item>
            <el-button type="primary" icon="Search" @click="handleRechargeQuery">搜索</el-button>
            <el-button icon="Refresh" @click="resetRechargeQuery">重置</el-button>
          </el-form-item>
        </el-form>

        <el-table v-loading="rechargeLoading" :data="rechargeList">
          <el-table-column label="付款单号" prop="rechargeNo" width="200" show-overflow-tooltip />
          <el-table-column label="渠道" prop="supplierName" min-width="160" show-overflow-tooltip />
          <el-table-column label="币种" align="center" width="90">
            <template #default="scope">
              <el-tag :type="currencyTagType(scope.row.currency)" effect="plain" size="small">
                {{ currencyLabel(scope.row.currency) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="付款金额" align="right" width="140">
            <template #default="scope">
              <span class="amount-strong">{{ moneyC(scope.row.amount, scope.row.currency) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="付款方式" prop="payTypeName" width="120" />
          <el-table-column label="我方付款账户" prop="payAccount" min-width="140" show-overflow-tooltip>
            <template #default="scope">{{ scope.row.payAccount || "-" }}</template>
          </el-table-column>
          <el-table-column label="渠道收款户名" prop="receiverName" min-width="140" show-overflow-tooltip>
            <template #default="scope">{{ scope.row.receiverName || "-" }}</template>
          </el-table-column>
          <el-table-column label="付款时间" align="center" width="165">
            <template #default="scope">
              <span>{{ parseTime(scope.row.payTime, '{y}-{m}-{d} {h}:{i}') || "-" }}</span>
            </template>
          </el-table-column>
          <el-table-column label="银行流水号" prop="bankSerialNo" min-width="160" show-overflow-tooltip>
            <template #default="scope">{{ scope.row.bankSerialNo || "-" }}</template>
          </el-table-column>
          <el-table-column label="状态" align="center" width="100">
            <template #default="scope">
              <el-tag :type="auditTagType(scope.row.status)">{{ scope.row.statusName }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="登记人" prop="creatorName" width="100" />
          <el-table-column label="操作" align="center" width="140" fixed="right">
            <template #default="scope">
              <el-button
                v-if="Number(scope.row.status) === 0"
                link
                type="success"
                icon="Stamp"
                @click="openAudit('recharge', scope.row)"
                v-hasPermi="['crm:fund:supplier:recharge-audit']"
              >审核</el-button>
              <span v-else class="plain-text">{{ scope.row.auditorName || "-" }}</span>
            </template>
          </el-table-column>
        </el-table>

        <pagination
          v-show="rechargeTotal > 0"
          :total="rechargeTotal"
          v-model:page="rechargeQuery.pageNum"
          v-model:limit="rechargeQuery.pageSize"
          @pagination="getRecharges"
        />
      </el-tab-pane>

      <!-- 退回单 -->
      <el-tab-pane label="退回单" name="refund" lazy>
        <el-form :model="refundQuery" :inline="true" label-width="80px">
          <el-form-item label="渠道名称">
            <el-input
              v-model="refundQuery.supplierName"
              placeholder="请输入渠道名称"
              clearable
              style="width: 180px"
              @keyup.enter="handleRefundQuery"
            />
          </el-form-item>
          <el-form-item label="币种">
            <el-select v-model="refundQuery.currency" placeholder="全部" clearable style="width: 120px">
              <el-option v-for="item in CURRENCY_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
          </el-form-item>
          <el-form-item label="状态">
            <el-select v-model="refundQuery.status" placeholder="全部" clearable style="width: 140px">
              <el-option label="待审批" :value="0" />
              <el-option label="已退回" :value="1" />
              <el-option label="已驳回" :value="2" />
            </el-select>
          </el-form-item>
          <el-form-item>
            <el-button type="primary" icon="Search" @click="handleRefundQuery">搜索</el-button>
            <el-button icon="Refresh" @click="resetRefundQuery">重置</el-button>
          </el-form-item>
        </el-form>

        <el-table v-loading="refundLoading" :data="refundList">
          <el-table-column label="退回单号" prop="refundNo" width="200" show-overflow-tooltip />
          <el-table-column label="渠道" prop="supplierName" min-width="160" show-overflow-tooltip />
          <el-table-column label="币种" align="center" width="90">
            <template #default="scope">
              <el-tag :type="currencyTagType(scope.row.currency)" effect="plain" size="small">
                {{ currencyLabel(scope.row.currency) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="退回金额" align="right" width="140">
            <template #default="scope">
              <span class="amount-strong c-danger">{{ moneyC(scope.row.amount, scope.row.currency) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="退回原因" prop="reason" min-width="200" show-overflow-tooltip />
          <el-table-column label="我方收款户名" prop="receiveName" width="150" show-overflow-tooltip>
            <template #default="scope">{{ scope.row.receiveName || "-" }}</template>
          </el-table-column>
          <el-table-column label="到账凭证号" prop="voucherNo" width="150" show-overflow-tooltip>
            <template #default="scope">{{ scope.row.voucherNo || "-" }}</template>
          </el-table-column>
          <el-table-column label="状态" align="center" width="100">
            <template #default="scope">
              <el-tag :type="auditTagType(scope.row.status)">{{ scope.row.statusName }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="申请时间" align="center" width="165">
            <template #default="scope">
              <span>{{ parseTime(scope.row.createTime, '{y}-{m}-{d} {h}:{i}') || "-" }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" align="center" width="140" fixed="right">
            <template #default="scope">
              <el-button
                v-if="Number(scope.row.status) === 0"
                link
                type="success"
                icon="Stamp"
                @click="openAudit('refund', scope.row)"
                v-hasPermi="['crm:fund:supplier:refund-audit']"
              >审批</el-button>
              <span v-else class="plain-text">{{ scope.row.auditorName || "-" }}</span>
            </template>
          </el-table-column>
        </el-table>

        <pagination
          v-show="refundTotal > 0"
          :total="refundTotal"
          v-model:page="refundQuery.pageNum"
          v-model:limit="refundQuery.pageSize"
          @pagination="getRefunds"
        />
      </el-tab-pane>
    </el-tabs>

    <!-- 账户详情 + 流水 -->
    <el-drawer v-model="detailOpen" title="渠道账户详情" size="60%" append-to-body>
      <div v-if="detailAccount" v-loading="detailLoading">
        <el-descriptions :column="3" border size="small">
          <el-descriptions-item label="渠道">{{ detailAccount.supplierName }}</el-descriptions-item>
          <el-descriptions-item label="渠道编码">{{ detailAccount.supplierCode || "-" }}</el-descriptions-item>
          <el-descriptions-item label="账户币种">
            <el-tag :type="currencyTagType(detailAccount.currency)" effect="plain" size="small">
              {{ currencyLabel(detailAccount.currency) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="可用余额">
            <span class="amount-strong">{{ moneyC(detailAccount.balance, detailAccount.currency) }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="累计付款">
            {{ moneyC(detailAccount.totalRecharge, detailAccount.currency) }}
          </el-descriptions-item>
          <el-descriptions-item label="累计成本扣减">
            {{ moneyC(detailAccount.totalDeduct, detailAccount.currency) }}
          </el-descriptions-item>
          <el-descriptions-item label="累计退回">
            {{ moneyC(detailAccount.totalRefund, detailAccount.currency) }}
          </el-descriptions-item>
          <el-descriptions-item label="负责人">{{ detailAccount.ownerName || "-" }}</el-descriptions-item>
          <el-descriptions-item label="最近变动">
            {{ parseTime(detailAccount.lastFlowTime, '{y}-{m}-{d} {h}:{i}') || "-" }}
          </el-descriptions-item>
        </el-descriptions>

        <div class="drawer-toolbar">
          <el-select v-model="flowQuery.bizType" placeholder="全部类型" clearable style="width: 160px" @change="handleFlowQuery">
            <el-option v-for="item in BIZ_TYPES" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-button icon="Refresh" @click="getFlows">刷新</el-button>
        </div>

        <el-table v-loading="flowLoading" :data="flowList" size="small" max-height="420">
          <el-table-column label="流水号" prop="flowNo" width="190" show-overflow-tooltip />
          <el-table-column label="类型" prop="bizTypeName" width="110" />
          <el-table-column label="金额" align="right" width="140">
            <template #default="scope">
              <span :class="Number(scope.row.direction) === 1 ? 'c-success' : 'c-danger'">
                {{ Number(scope.row.direction) === 1 ? "+" : "-" }}{{ moneyC(scope.row.amount, scope.row.currency) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="变动后余额" align="right" width="150">
            <template #default="scope">{{ moneyC(scope.row.balanceAfter, scope.row.currency) }}</template>
          </el-table-column>
          <el-table-column label="关联单号" prop="bizNo" min-width="180" show-overflow-tooltip />
          <el-table-column label="操作人" prop="operatorName" width="100">
            <template #default="scope">{{ scope.row.operatorName || "-" }}</template>
          </el-table-column>
          <el-table-column label="时间" align="center" width="160">
            <template #default="scope">
              <span>{{ parseTime(scope.row.flowTime, '{y}-{m}-{d} {h}:{i}') || "-" }}</span>
            </template>
          </el-table-column>
          <el-table-column label="备注" prop="remark" min-width="160" show-overflow-tooltip />
        </el-table>

        <pagination
          v-show="flowTotal > 0"
          :total="flowTotal"
          v-model:page="flowQuery.pageNum"
          v-model:limit="flowQuery.pageSize"
          @pagination="getFlows"
        />
      </div>
    </el-drawer>

    <!-- 付款登记 -->
    <el-dialog title="渠道付款登记" v-model="rechargeOpen" width="600px" append-to-body>
      <el-form :model="rechargeForm" :rules="rechargeRules" ref="rechargeFormRef" label-width="110px">
        <el-form-item label="渠道" prop="supplierId">
          <el-select
            v-model="rechargeForm.supplierId"
            placeholder="请选择渠道"
            filterable
            :disabled="!!rechargeForm.supplierLocked"
            style="width: 100%"
            @change="onRechargeSupplierChange"
          >
            <el-option
              v-for="item in supplierOptions"
              :key="item.id"
              :label="`${item.name}（${currencyLabel(item.currency)}）`"
              :value="item.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="记账币种">
          <el-tag v-if="rechargeForm.currency" :type="currencyTagType(rechargeForm.currency)" effect="plain">
            {{ currencyLabel(rechargeForm.currency) }}
          </el-tag>
          <span v-else class="plain-text">选择渠道后自动带出</span>
          <div class="form-tip">记账币种恒等于渠道计费币种，不可修改</div>
        </el-form-item>
        <el-form-item label="付款金额" prop="amount">
          <el-input
            v-model="rechargeForm.amount"
            :placeholder="`请输入付款金额（${currencySymbol(rechargeForm.currency)}），最多 8 位小数`"
          />
        </el-form-item>
        <el-form-item label="付款方式" prop="payType">
          <el-select v-model="rechargeForm.payType" style="width: 100%">
            <el-option label="对公转账" :value="1" />
            <el-option label="平台余额划转" :value="2" />
            <el-option label="其他" :value="3" />
          </el-select>
        </el-form-item>
        <el-form-item label="我方付款账户">
          <el-input v-model="rechargeForm.payAccount" placeholder="平台付款账户户名" maxlength="200" />
        </el-form-item>
        <el-form-item label="渠道收款户名">
          <el-input v-model="rechargeForm.receiverName" placeholder="默认取渠道名称" maxlength="200" />
        </el-form-item>
        <el-form-item label="渠道收款账号">
          <el-input v-model="rechargeForm.receiverAccount" placeholder="建议只填后四位" maxlength="64" />
        </el-form-item>
        <el-form-item label="付款时间">
          <el-date-picker
            v-model="rechargeForm.payTime"
            type="datetime"
            value-format="YYYY-MM-DD HH:mm:ss"
            placeholder="请选择付款时间"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="银行流水号" prop="bankSerialNo">
          <el-input v-model="rechargeForm.bankSerialNo" placeholder="同一渠道下唯一，用于防止重复登记" maxlength="128" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="rechargeForm.remark" type="textarea" :rows="2" maxlength="480" show-word-limit />
        </el-form-item>
        <el-alert
          type="info"
          :closable="false"
          show-icon
          title="登记后不会立即入账，需财务审核通过才计入渠道预付款余额"
        />
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" :loading="rechargeSubmitting" @click="submitRecharge">提交</el-button>
          <el-button @click="rechargeOpen = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 退回申请 -->
    <el-dialog title="渠道退回申请" v-model="refundOpen" width="600px" append-to-body>
      <el-form :model="refundForm" :rules="refundRules" ref="refundFormRef" label-width="110px">
        <el-form-item label="渠道">
          <span class="plain-text">{{ refundForm.supplierName }}</span>
          <el-tag v-if="refundForm.currency" :type="currencyTagType(refundForm.currency)" effect="plain" size="small" class="ml4">
            {{ currencyLabel(refundForm.currency) }}
          </el-tag>
        </el-form-item>
        <el-form-item label="可用余额">
          <span class="amount-strong">{{ moneyC(refundAvailable, refundForm.currency) }}</span>
        </el-form-item>
        <el-form-item label="退回金额" prop="amount">
          <el-input v-model="refundForm.amount" :placeholder="`不得超过${currencyLabel(refundForm.currency)}账户可用余额`" />
        </el-form-item>
        <el-form-item label="退回方式" prop="refundType">
          <el-radio-group v-model="refundForm.refundType">
            <el-radio :value="1">原路退回</el-radio>
            <el-radio :value="2">其他方式</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="我方收款户名">
          <el-input v-model="refundForm.receiveName" maxlength="200" />
        </el-form-item>
        <el-form-item label="我方收款账号">
          <el-input v-model="refundForm.receiveAccount" maxlength="64" />
        </el-form-item>
        <el-form-item label="我方开户行">
          <el-input v-model="refundForm.receiveBank" maxlength="200" />
        </el-form-item>
        <el-form-item label="到账凭证号">
          <el-input v-model="refundForm.voucherNo" maxlength="128" />
        </el-form-item>
        <el-form-item label="退回原因" prop="reason">
          <el-input v-model="refundForm.reason" type="textarea" :rows="2" maxlength="480" show-word-limit />
        </el-form-item>
        <el-alert
          type="warning"
          :closable="false"
          show-icon
          title="退回表示渠道把预付款退回平台，审批通过后渠道账户余额将减少"
        />
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" :loading="refundSubmitting" @click="submitRefund">提交</el-button>
          <el-button @click="refundOpen = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 人工调账 -->
    <el-dialog title="渠道人工调账" v-model="adjustOpen" width="540px" append-to-body>
      <el-form :model="adjustForm" :rules="adjustRules" ref="adjustFormRef" label-width="100px">
        <el-form-item label="渠道">
          <span class="plain-text">{{ adjustForm.supplierName }}</span>
        </el-form-item>
        <el-form-item label="账户币种">
          <el-tag :type="currencyTagType(adjustForm.currency)" effect="plain">{{ currencyLabel(adjustForm.currency) }}</el-tag>
        </el-form-item>
        <el-form-item label="当前余额">
          <span class="amount-strong">{{ moneyC(adjustForm.balance, adjustForm.currency) }}</span>
        </el-form-item>
        <el-form-item label="调账方向" prop="direction">
          <el-radio-group v-model="adjustForm.direction">
            <el-radio :value="1">调增</el-radio>
            <el-radio :value="2">调减</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="调账金额" prop="amount">
          <el-input v-model="adjustForm.amount" placeholder="请输入金额" />
        </el-form-item>
        <el-form-item label="调账原因" prop="reason">
          <el-input v-model="adjustForm.reason" type="textarea" :rows="3" maxlength="480" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" :loading="adjustSubmitting" @click="submitAdjust">确定</el-button>
          <el-button @click="adjustOpen = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 付款 / 退回审核 -->
    <el-dialog :title="auditDialog.title" v-model="auditOpen" width="520px" append-to-body>
      <el-form label-width="100px">
        <el-form-item label="单号">
          <span class="plain-text">{{ auditDialog.bizNo }}</span>
        </el-form-item>
        <el-form-item label="金额">
          <span class="amount-strong">{{ moneyC(auditDialog.amount, auditDialog.currency) }}</span>
        </el-form-item>
        <el-form-item label="审核结果">
          <el-radio-group v-model="auditDialog.pass">
            <el-radio :value="true">通过</el-radio>
            <el-radio :value="false">驳回</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="审核意见">
          <el-input v-model="auditDialog.remark" type="textarea" :rows="3" maxlength="480" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" :loading="auditSubmitting" @click="submitAudit">确定</el-button>
          <el-button @click="auditOpen = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="SupplierFundChannel">
import {
  listSupplierFundAccount,
  getSupplierFundAccount,
  getSupplierFundSummary,
  listSupplierFundFlow,
  listSupplierRecharge,
  createSupplierRecharge,
  auditSupplierRecharge,
  listSupplierRefund,
  createSupplierRefund,
  auditSupplierRefund,
  adjustSupplierFund,
  checkSupplierFund,
  getSupplierFundOptions
} from "@/api/crm/supplierFund"
import { parseTime } from "@/utils/ruoyi"
import {
  CURRENCY_OPTIONS,
  DEFAULT_CURRENCY,
  currencyLabel,
  currencySymbol,
  currencyTagType,
  normalizeCurrency
} from "@/utils/crmCurrency"

const { proxy } = getCurrentInstance()

/** 流水类型，与后端 SupplierFundBizTypeEnum 一致 */
const BIZ_TYPES = [
  { value: 1, label: "付款" },
  { value: 2, label: "成本扣减" },
  { value: 3, label: "退回" },
  { value: 4, label: "人工调增" },
  { value: 5, label: "人工调减" },
  { value: 6, label: "冲销退回" },
  { value: 7, label: "期初余额" },
  { value: 8, label: "成本扣减撤销" },
  { value: 9, label: "撤销冲销" }
]

const activeSub = ref("account")
const summary = ref({})
/** 汇总卡当前币种：人民币/美元各自独立统计 */
const summaryCurrency = ref(DEFAULT_CURRENCY)
const supplierOptions = ref([])

/* ---------------- 渠道账户 ---------------- */
const accountLoading = ref(false)
const accountList = ref([])
const accountTotal = ref(0)
const accountQuery = ref({
  pageNum: 1,
  pageSize: 10,
  supplierName: undefined,
  supplierCode: undefined,
  currency: undefined,
  hasBalance: undefined
})

/* ---------------- 流水 ---------------- */
const detailOpen = ref(false)
const detailLoading = ref(false)
const detailAccount = ref(null)
const flowLoading = ref(false)
const flowList = ref([])
const flowTotal = ref(0)
const flowQuery = ref({ pageNum: 1, pageSize: 20, supplierId: undefined, bizType: undefined })

/* ---------------- 付款单 ---------------- */
const rechargeLoading = ref(false)
const rechargeList = ref([])
const rechargeTotal = ref(0)
const rechargeQuery = ref({ pageNum: 1, pageSize: 10, supplierName: undefined, currency: undefined, status: undefined })

/* ---------------- 退回单 ---------------- */
const refundLoading = ref(false)
const refundList = ref([])
const refundTotal = ref(0)
const refundQuery = ref({ pageNum: 1, pageSize: 10, supplierName: undefined, currency: undefined, status: undefined })

/* ---------------- 弹窗 ---------------- */
const rechargeOpen = ref(false)
const rechargeSubmitting = ref(false)
const rechargeFormRef = ref()
const rechargeForm = ref({})
const rechargeRules = {
  supplierId: [{ required: true, message: "请选择渠道", trigger: "change" }],
  amount: [
    { required: true, message: "请输入付款金额", trigger: "blur" },
    { pattern: /^\d+(\.\d{1,8})?$/, message: "金额格式不正确，最多 8 位小数", trigger: "blur" },
    {
      validator: (rule, value, callback) => {
        if (value !== undefined && Number(value) <= 0) {
          callback(new Error("付款金额必须大于 0"))
        } else {
          callback()
        }
      },
      trigger: "blur"
    }
  ]
}

const refundOpen = ref(false)
const refundSubmitting = ref(false)
const refundFormRef = ref()
const refundForm = ref({})
const refundAvailable = ref(0)
const refundRules = {
  amount: [
    { required: true, message: "请输入退回金额", trigger: "blur" },
    {
      validator: (rule, value, callback) => {
        if (value !== undefined && Number(value) > Number(refundAvailable.value)) {
          callback(new Error("退回金额不能超过可用余额"))
        } else {
          callback()
        }
      },
      trigger: "blur"
    }
  ],
  reason: [{ required: true, message: "请填写退回原因", trigger: "blur" }]
}

const adjustOpen = ref(false)
const adjustSubmitting = ref(false)
const adjustFormRef = ref()
const adjustForm = ref({})
const adjustRules = {
  direction: [{ required: true, message: "请选择调账方向", trigger: "change" }],
  amount: [{ required: true, message: "请输入调账金额", trigger: "blur" }],
  reason: [{ required: true, message: "请填写调账原因", trigger: "blur" }]
}

const auditOpen = ref(false)
const auditSubmitting = ref(false)
const auditDialog = ref({
  type: "recharge",
  title: "",
  id: null,
  bizNo: "",
  amount: 0,
  currency: DEFAULT_CURRENCY,
  pass: true,
  remark: ""
})

/* ---------------- 展示工具 ---------------- */
function money(value) {
  if (value === null || value === undefined || value === "") {
    return "-"
  }
  return Number(value).toLocaleString("zh-CN", { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

/** 带币种符号的金额展示，多币种下必须成对出现，避免跨币种误读 */
function moneyC(value, currency) {
  const text = money(value)
  return text === "-" ? text : currencySymbol(currency) + text
}

function full(value) {
  if (value === null || value === undefined || value === "") {
    return ""
  }
  return Number(value).toFixed(8)
}

function auditTagType(status) {
  const value = Number(status)
  if (value === 0) return "warning"
  if (value === 1) return "success"
  return "info"
}

/* ---------------- 数据加载 ---------------- */
function getSummary() {
  return getSupplierFundSummary(summaryCurrency.value).then(res => {
    summary.value = res.data || {}
  })
}

function getAccounts() {
  accountLoading.value = true
  return listSupplierFundAccount(accountQuery.value).then(res => {
    accountList.value = res.rows || []
    accountTotal.value = res.total || 0
  }).finally(() => {
    accountLoading.value = false
  })
}

function handleAccountQuery() {
  accountQuery.value.pageNum = 1
  getAccounts()
}

function resetAccountQuery() {
  accountQuery.value = {
    pageNum: 1,
    pageSize: 10,
    supplierName: undefined,
    supplierCode: undefined,
    currency: undefined,
    hasBalance: undefined
  }
  getAccounts()
}

function getFlows() {
  flowLoading.value = true
  return listSupplierFundFlow(flowQuery.value).then(res => {
    flowList.value = res.rows || []
    flowTotal.value = res.total || 0
  }).finally(() => {
    flowLoading.value = false
  })
}

function handleFlowQuery() {
  flowQuery.value.pageNum = 1
  getFlows()
}

function getRecharges() {
  rechargeLoading.value = true
  return listSupplierRecharge(rechargeQuery.value).then(res => {
    rechargeList.value = res.rows || []
    rechargeTotal.value = res.total || 0
  }).finally(() => {
    rechargeLoading.value = false
  })
}

function handleRechargeQuery() {
  rechargeQuery.value.pageNum = 1
  getRecharges()
}

function resetRechargeQuery() {
  rechargeQuery.value = { pageNum: 1, pageSize: 10, supplierName: undefined, currency: undefined, status: undefined }
  getRecharges()
}

function getRefunds() {
  refundLoading.value = true
  return listSupplierRefund(refundQuery.value).then(res => {
    refundList.value = res.rows || []
    refundTotal.value = res.total || 0
  }).finally(() => {
    refundLoading.value = false
  })
}

function handleRefundQuery() {
  refundQuery.value.pageNum = 1
  getRefunds()
}

function resetRefundQuery() {
  refundQuery.value = { pageNum: 1, pageSize: 10, supplierName: undefined, currency: undefined, status: undefined }
  getRefunds()
}

function loadAll() {
  getSummary()
  getAccounts()
}

function onSubChange(name) {
  if (name === "recharge" && !rechargeList.value.length) {
    getRecharges()
  }
  if (name === "refund" && !refundList.value.length) {
    getRefunds()
  }
}

function loadSupplierOptions() {
  if (supplierOptions.value.length) {
    return
  }
  getSupplierFundOptions().then(res => {
    supplierOptions.value = res.data || []
  })
}

/* ---------------- 账户详情 ---------------- */
function openDetail(row) {
  detailOpen.value = true
  detailLoading.value = true
  detailAccount.value = null
  flowQuery.value = { pageNum: 1, pageSize: 20, supplierId: row.supplierId, bizType: undefined }
  getSupplierFundAccount(row.supplierId).then(res => {
    detailAccount.value = res.data || null
    flowList.value = []
    flowTotal.value = 0
    getFlows()
  }).finally(() => {
    detailLoading.value = false
  })
}

/* ---------------- 付款登记 ---------------- */
function openRecharge(row) {
  loadSupplierOptions()
  rechargeForm.value = {
    supplierId: row ? row.supplierId : undefined,
    supplierLocked: !!row,
    currency: row ? normalizeCurrency(row.currency) : undefined,
    amount: undefined,
    payType: 1,
    payAccount: undefined,
    receiverName: row ? row.supplierName : undefined,
    receiverAccount: undefined,
    payTime: parseTime(new Date(), "{y}-{m}-{d} {h}:{i}:{s}"),
    bankSerialNo: undefined,
    remark: undefined
  }
  rechargeOpen.value = true
  nextTick(() => rechargeFormRef.value && rechargeFormRef.value.clearValidate())
}

/** 渠道切换时带出记账币种（币种只读，恒等于渠道计费币种） */
function onRechargeSupplierChange(supplierId) {
  const target = supplierOptions.value.find(item => item.id === supplierId)
  rechargeForm.value.currency = target ? normalizeCurrency(target.currency) : undefined
  rechargeForm.value.receiverName = target ? target.name : undefined
}

function submitRecharge() {
  rechargeFormRef.value.validate(valid => {
    if (!valid) {
      return
    }
    rechargeSubmitting.value = true
    createSupplierRecharge({
      supplierId: rechargeForm.value.supplierId,
      amount: rechargeForm.value.amount,
      payType: rechargeForm.value.payType,
      payAccount: rechargeForm.value.payAccount,
      receiverName: rechargeForm.value.receiverName,
      receiverAccount: rechargeForm.value.receiverAccount,
      payTime: rechargeForm.value.payTime,
      bankSerialNo: rechargeForm.value.bankSerialNo,
      remark: rechargeForm.value.remark
    }).then(res => {
      proxy.$modal.msgSuccess(`付款单 ${res.data} 已提交，待财务审核入账`)
      rechargeOpen.value = false
      getSummary()
      if (activeSub.value === "recharge") {
        getRecharges()
      }
    }).finally(() => {
      rechargeSubmitting.value = false
    })
  })
}

/* ---------------- 退回 ---------------- */
function openRefund(row) {
  refundForm.value = {
    supplierId: row.supplierId,
    supplierName: row.supplierName,
    currency: normalizeCurrency(row.currency),
    amount: undefined,
    refundType: 1,
    receiveName: undefined,
    receiveAccount: undefined,
    receiveBank: undefined,
    voucherNo: undefined,
    reason: undefined
  }
  refundAvailable.value = row.availableBalance === undefined ? row.balance : row.availableBalance
  refundOpen.value = true
  nextTick(() => refundFormRef.value && refundFormRef.value.clearValidate())
}

function submitRefund() {
  refundFormRef.value.validate(valid => {
    if (!valid) {
      return
    }
    refundSubmitting.value = true
    createSupplierRefund({
      supplierId: refundForm.value.supplierId,
      amount: refundForm.value.amount,
      refundType: refundForm.value.refundType,
      receiveName: refundForm.value.receiveName,
      receiveAccount: refundForm.value.receiveAccount,
      receiveBank: refundForm.value.receiveBank,
      voucherNo: refundForm.value.voucherNo,
      reason: refundForm.value.reason
    }).then(res => {
      proxy.$modal.msgSuccess(`退回单 ${res.data} 已提交，待审批`)
      refundOpen.value = false
      if (activeSub.value === "refund") {
        getRefunds()
      }
    }).finally(() => {
      refundSubmitting.value = false
    })
  })
}

/* ---------------- 调账 ---------------- */
function openAdjust(row) {
  adjustForm.value = {
    supplierId: row.supplierId,
    supplierName: row.supplierName,
    currency: normalizeCurrency(row.currency),
    balance: row.balance,
    direction: 1,
    amount: undefined,
    reason: undefined
  }
  adjustOpen.value = true
  nextTick(() => adjustFormRef.value && adjustFormRef.value.clearValidate())
}

function submitAdjust() {
  adjustFormRef.value.validate(valid => {
    if (!valid) {
      return
    }
    adjustSubmitting.value = true
    adjustSupplierFund({
      supplierId: adjustForm.value.supplierId,
      amount: adjustForm.value.amount,
      direction: adjustForm.value.direction,
      reason: adjustForm.value.reason
    }).then(res => {
      const flow = res.data || {}
      proxy.$modal.msgSuccess(`调账成功，当前余额 ${moneyC(flow.balanceAfter, adjustForm.value.currency)}`)
      adjustOpen.value = false
      loadAll()
      if (detailOpen.value && flowQuery.value.supplierId === adjustForm.value.supplierId) {
        getFlows()
      }
    }).finally(() => {
      adjustSubmitting.value = false
    })
  })
}

/* ---------------- 审核 ---------------- */
function openAudit(type, row) {
  auditDialog.value = {
    type,
    title: type === "recharge" ? "付款审核" : "退回审批",
    id: row.id,
    bizNo: type === "recharge" ? row.rechargeNo : row.refundNo,
    amount: row.amount,
    currency: normalizeCurrency(row.currency),
    pass: true,
    remark: ""
  }
  auditOpen.value = true
}

function submitAudit() {
  const payload = {
    id: auditDialog.value.id,
    pass: auditDialog.value.pass,
    remark: auditDialog.value.remark
  }
  if (!payload.pass && !String(payload.remark || "").trim()) {
    proxy.$modal.msgWarning("驳回时请填写原因")
    return
  }
  auditSubmitting.value = true
  const action = auditDialog.value.type === "recharge" ? auditSupplierRecharge : auditSupplierRefund
  action(payload).then(() => {
    proxy.$modal.msgSuccess(payload.pass ? "已通过" : "已驳回")
    auditOpen.value = false
    if (auditDialog.value.type === "recharge") {
      getRecharges()
    } else {
      getRefunds()
    }
    getSummary()
    getAccounts()
  }).finally(() => {
    auditSubmitting.value = false
  })
}

/* ---------------- 账实校验 ---------------- */
function handleCheckFund() {
  checkSupplierFund().then(res => {
    const list = res.data || []
    if (!list.length) {
      proxy.$modal.msgSuccess("账实一致，未发现差异")
      return
    }
    const detail = list
      .slice(0, 5)
      .map(item => {
        const cur = normalizeCurrency(item.currency)
        return `${item.supplierName}（${currencyLabel(cur)}）：余额 ${moneyC(item.balance, cur)}，流水 ${moneyC(item.flowSum, cur)}，差额 ${moneyC(item.diff, cur)}`
      })
      .join("；")
    proxy.$alert(detail, `发现 ${list.length} 个账户账实不一致`, { type: "warning" })
  })
}

loadAll()
loadSupplierOptions()
</script>

<style scoped>
.summary-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}

.summary-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.summary-row {
  margin-bottom: 12px;
}

.summary-card {
  display: flex;
  flex-direction: column;
  padding: 14px 16px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  background: var(--el-bg-color);
}

.summary-label {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.summary-value {
  margin-top: 6px;
  font-size: 22px;
  font-weight: 600;
  line-height: 1.2;
}

.summary-sub {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-placeholder);
}

.amount-strong {
  font-weight: 600;
}

.c-primary {
  color: var(--el-color-primary);
}

.c-success {
  color: var(--el-color-success);
}

.c-danger {
  color: var(--el-color-danger);
}

.plain-text {
  color: var(--el-text-color-regular);
}

.mb8 {
  margin-bottom: 8px;
}

.ml4 {
  margin-left: 4px;
}

.form-tip {
  margin-top: 2px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-placeholder);
}

.drawer-toolbar {
  display: flex;
  gap: 8px;
  margin: 12px 0 8px;
}
</style>
