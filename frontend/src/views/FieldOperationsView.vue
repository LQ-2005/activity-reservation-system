<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { api } from '../api'
import { applicationStatusLabels, formatDateTime, toLocalInput } from '../format'
import type {
  ApplicationView,
  EquipmentAsset,
  FieldActivityDetail,
  FieldEquipmentGroup,
  LoanReturnResult,
  ResourceView,
  ReturnCondition,
} from '../types'

const activities = ref<ApplicationView[]>([])
const resources = ref<ResourceView[]>([])
const detail = ref<FieldActivityDetail | null>(null)
const loading = ref(false)
const detailLoading = ref(false)
const actionLoading = ref(false)
const error = ref('')
const notice = ref('')
const selectionAlert = ref('')
const selectedAssets = reactive<Record<string, boolean>>({})
const returnConditions = reactive<Record<string, ReturnCondition>>({})
const returnDescriptions = reactive<Record<string, string>>({})
const checkoutForm = reactive({
  dueAt: '',
  notes: '',
})
const checkInForm = reactive({
  attendeeCount: 0,
  notes: '',
})

const resourceNames = computed(() =>
  new Map(resources.value.map((resource) => [resource.key, resource.name])),
)

const selectedAssetIds = computed(() =>
  Object.entries(selectedAssets)
    .filter(([, selected]) => selected)
    .map(([id]) => id),
)

const availableAssetCount = computed(
  () =>
    detail.value?.equipment.reduce(
      (total, group) =>
        total + group.assets.filter((asset) => asset.state === 'AVAILABLE').length,
      0,
    ) ?? 0,
)

const checkoutGroups = computed(() =>
  (detail.value?.equipment ?? []).filter(
    (group) => recordedQuantity(group) < group.requestedQuantity,
  ),
)

const checkoutSelectionComplete = computed(
  () =>
    checkoutGroups.value.length > 0
    && checkoutGroups.value.every(
      (group) =>
        recordedQuantity(group) + selectedQuantity(group) === group.requestedQuantity,
    ),
)

const totalRemainingQuantity = computed(() =>
  checkoutGroups.value.reduce(
    (total, group) =>
      total + Math.max(
        0,
        group.requestedQuantity - recordedQuantity(group) - selectedQuantity(group),
      ),
    0,
  ),
)

function resourceLabel(resourceKey: string) {
  const name = resourceNames.value.get(resourceKey)
  if (name) return name
  const [type, code] = resourceKey.split(':', 2)
  return type === 'VENUE' ? `场地 ${code}` : `设备 ${code}`
}

function assetStateLabel(state: string) {
  return (
    {
      AVAILABLE: '可借',
      RESERVED: '已预留',
      LOANED: '已借出',
      MAINTENANCE: '维护中',
      BROKEN: '已损坏',
      MISSING: '缺失',
      RETIRED: '已停用',
    }[state] ?? state
  )
}

function loanStatusLabel(status: string) {
  return (
    {
      PENDING_CHECKOUT: '待借出',
      CHECKED_OUT: '借出中',
      RETURNED: '已归还',
      OVERDUE: '已逾期',
      EXCEPTION: '异常待处理',
      CANCELLED: '已取消',
    }[status] ?? status
  )
}

function returnConditionLabel(condition: ReturnCondition | null) {
  if (!condition) return '—'
  return {
    GOOD: '完好',
    DAMAGED: '损坏',
    MISSING: '缺失',
    INCOMPLETE: '配件不全',
  }[condition]
}

function assetNumber(assetCode: string) {
  return assetCode.match(/(\d+)$/)?.[1] ?? assetCode
}

function serialNumber(serial: string | null) {
  if (!serial) return '未登记'
  return serial.match(/(\d+)$/)?.[1] ?? serial
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [activityData, resourceData] = await Promise.all([
      api.get<ApplicationView[]>('/field/activities'),
      api.get<ResourceView[]>('/resources'),
    ])
    activities.value = activityData
    resources.value = resourceData
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '现场台账载入失败'
  } finally {
    loading.value = false
  }
}

async function openDetail(activityId: string) {
  detailLoading.value = true
  error.value = ''
  notice.value = ''
  selectionAlert.value = ''
  try {
    const data = await api.get<FieldActivityDetail>(`/field/activities/${activityId}`)
    applyDetail(data)
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '现场信息载入失败'
  } finally {
    detailLoading.value = false
  }
}

function applyDetail(data: FieldActivityDetail) {
  detail.value = data
  checkInForm.attendeeCount = data.checkIn?.attendeeCount ?? data.application.participantCount
  checkInForm.notes = ''
  checkoutForm.notes = ''
  checkoutForm.dueAt = toLocalInput(new Date(data.dueAt))
  for (const key of Object.keys(selectedAssets)) delete selectedAssets[key]
  selectionAlert.value = ''
  for (const loan of data.loans) {
    returnConditions[loan.id] ??= 'GOOD'
  }
}

async function refreshDetail() {
  if (!detail.value) return
  await openDetail(detail.value.application.id)
}

async function checkIn() {
  if (!detail.value) return
  actionLoading.value = true
  error.value = ''
  notice.value = ''
  try {
    detail.value = await api.post<FieldActivityDetail>(
      `/field/activities/${detail.value.application.id}/check-in`,
      {
        attendeeCount: checkInForm.attendeeCount,
        notes: checkInForm.notes,
      },
    )
    notice.value = '签到成功，活动已进入执行中。'
    await load()
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '签到失败'
  } finally {
    actionLoading.value = false
  }
}

function recordedQuantity(group: FieldEquipmentGroup) {
  return group.loanedQuantity + group.returnedQuantity
}

function selectedQuantity(group: FieldEquipmentGroup) {
  return group.assets.filter((asset) => selectedAssets[asset.id]).length
}

function remainingQuantity(group: FieldEquipmentGroup) {
  return Math.max(
    0,
    group.requestedQuantity - recordedQuantity(group) - selectedQuantity(group),
  )
}

function toggleAsset(asset: EquipmentAsset) {
  if (asset.state !== 'AVAILABLE') return
  const group = detail.value?.equipment.find(
    (item) => item.resourceKey === asset.equipmentKey,
  )
  if (!group) return
  if (!selectedAssets[asset.id] && remainingQuantity(group) === 0) {
    selectionAlert.value =
      `${group.equipmentName}申请 ${group.requestedQuantity} 件，`
      + `当前已经选满 ${group.requestedQuantity} 件，不能继续多选。`
    return
  }
  selectedAssets[asset.id] = !selectedAssets[asset.id]
}

async function checkout() {
  if (!detail.value) return
  if (!checkoutSelectionComplete.value) {
    selectionAlert.value = `请按申请数量勾选全部设备，当前还需选择 ${totalRemainingQuantity.value} 件。`
    return
  }
  actionLoading.value = true
  error.value = ''
  notice.value = ''
  try {
    detail.value = await api.post<FieldActivityDetail>(
      `/field/activities/${detail.value.application.id}/loans`,
      {
        assetIds: selectedAssetIds.value,
        dueAt: checkoutForm.dueAt,
        notes: checkoutForm.notes,
      },
    )
    notice.value = `已借出 ${selectedAssetIds.value.length} 件设备。`
    applyDetail(detail.value)
    await load()
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '设备借出失败'
  } finally {
    actionLoading.value = false
  }
}

async function returnLoan(loanId: string) {
  const condition = returnConditions[loanId] ?? 'GOOD'
  const description = returnDescriptions[loanId]?.trim() ?? ''
  if (condition !== 'GOOD' && !description) {
    error.value = '设备存在异常时必须填写异常说明'
    return
  }
  actionLoading.value = true
  error.value = ''
  notice.value = ''
  try {
    const result = await api.post<LoanReturnResult>(`/field/loans/${loanId}/return`, {
      condition,
      issueDescription: description,
    })
    detail.value = result.activity
    returnDescriptions[loanId] = ''
    notice.value =
      result.affectedReservations.length > 0
        ? `设备已登记归还，影响 ${result.affectedReservations.length} 项后续预约，请及时处理。`
        : '设备已登记归还。'
    await load()
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '设备归还失败'
  } finally {
    actionLoading.value = false
  }
}

async function completeActivity() {
  if (!detail.value) return
  actionLoading.value = true
  error.value = ''
  notice.value = ''
  try {
    detail.value = await api.post<FieldActivityDetail>(
      `/field/activities/${detail.value.application.id}/complete`,
    )
    notice.value = '活动已完成，设备借还记录全部结清。'
    await load()
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '活动完成失败'
  } finally {
    actionLoading.value = false
  }
}

function groupAvailableAssets(group: FieldEquipmentGroup) {
  return group.assets.filter((asset) => asset.state === 'AVAILABLE')
}

onMounted(load)
</script>

<template>
  <section>
    <div v-if="error" class="alert error">{{ error }}</div>
    <div v-if="notice" class="alert success">{{ notice }}</div>
    <div v-if="!loading && !activities.length" class="empty">暂无已确认或执行中的活动。</div>

    <div class="list">
      <article v-for="activity in activities" :key="activity.id" class="card">
        <div class="card-body">
          <div class="list-row" style="padding: 0; border: 0">
            <div>
              <h3>{{ activity.title }}</h3>
              <div class="approval-meta">
                <span>活动时间</span>
                <strong>
                  {{ formatDateTime(activity.startsAt) }}
                  至
                  {{ formatDateTime(activity.endsAt) }}
                </strong>
                <span>发起人</span>
                <strong>{{ activity.ownerName }}</strong>
                <span>现场负责人</span><strong>{{ activity.onsiteName }}</strong>
              </div>
            </div>
            <span class="status" :class="activity.status">
              {{ applicationStatusLabels[activity.status] }}
            </span>
          </div>
          <div class="resource-grid" style="margin-top: 16px">
            <div v-for="demand in activity.demands" :key="demand.id" class="resource-option">
              <header>
                <div>
                  <strong>{{ resourceLabel(demand.resourceKey) }}</strong><br />
                  <small>计划数量 {{ demand.quantity }}</small>
                </div>
                <span class="tag">{{ demand.resourceType === 'VENUE' ? '场地' : '设备' }}</span>
              </header>
            </div>
          </div>
          <div class="actions" style="margin-top: 16px">
            <button class="button" :disabled="detailLoading" @click="openDetail(activity.id)">
              {{ activity.status === 'CONFIRMED' ? '负责人签到与现场准备' : '现场管理' }}
            </button>
          </div>
        </div>
      </article>
    </div>

    <div v-if="detail" class="modal-backdrop" @click.self="detail = null">
      <article class="modal-card field-modal">
        <header class="modal-header">
          <div>
            <h2>{{ detail.application.title }}</h2>
            <span class="status" :class="detail.application.status">
              {{ applicationStatusLabels[detail.application.status] }}
            </span>
          </div>
          <button class="icon-close" aria-label="关闭" @click="detail = null">×</button>
        </header>

        <div class="modal-body">
          <div v-if="error" class="alert error">{{ error }}</div>
          <div v-if="notice" class="alert success">{{ notice }}</div>

          <div class="field-summary">
            <div>
              <span>活动时间</span>
              <strong>
                {{ formatDateTime(detail.application.startsAt) }}
                至
                {{ formatDateTime(detail.application.endsAt) }}
              </strong>
            </div>
            <div>
              <span>现场负责人</span>
              <strong>{{ detail.onsiteName }}</strong>
            </div>
            <div>
              <span>参与人数</span>
              <strong>{{ detail.application.participantCount }} 人</strong>
            </div>
          </div>

          <section v-if="detail.canCheckIn" class="field-section check-in-panel">
            <div class="section-heading">
              <div>
                <h3>活动签到</h3>
                <p>签到后先办理设备借出，活动结束后再办理设备归还。</p>
              </div>
            </div>
            <div class="form-grid">
              <div class="field">
                <label>实际到场人数</label>
                <input v-model.number="checkInForm.attendeeCount" type="number" min="0" />
              </div>
              <div class="field full">
                <label>签到备注</label>
                <textarea v-model.trim="checkInForm.notes" placeholder="选填" />
              </div>
            </div>
            <button class="button check-in-submit" :disabled="actionLoading" @click="checkIn">
              {{ actionLoading ? '签到中…' : '确认签到' }}
            </button>
          </section>

          <section v-if="detail.checkIn" class="field-section">
            <div class="section-heading">
              <div>
                <h3>签到记录</h3>
                <p>
                  {{ formatDateTime(detail.checkIn.checkedInAt) }}
                  · {{ detail.checkIn.checkedInByName }}
                  · 到场 {{ detail.checkIn.attendeeCount ?? '—' }} 人
                </p>
              </div>
              <span class="status APPROVED">门禁已校验</span>
            </div>
          </section>

          <section
            v-if="detail.application.status === 'IN_PROGRESS' && checkoutGroups.length"
            class="field-section"
          >
            <div class="section-heading">
              <div>
                <h3>设备借出</h3>
                <p>按实物编号逐件登记，借出数量不能超过申请数量。</p>
              </div>
              <span class="tag">当前可借 {{ availableAssetCount }} 件</span>
            </div>

            <div class="equipment-handover-list">
              <article
                v-for="group in checkoutGroups"
                :key="group.resourceKey"
                class="handover-group"
              >
                <header>
                  <div>
                    <strong>{{ group.equipmentName }}</strong>
                    <small>
                      申请 {{ group.requestedQuantity }} 件
                      · 借出中 {{ group.loanedQuantity }}
                      · 已登记归还 {{ group.returnedQuantity }}
                    </small>
                  </div>
                  <span class="selection-count">
                    已选 {{ selectedQuantity(group) }} / 还需 {{ remainingQuantity(group) }}
                  </span>
                </header>
                <div class="asset-grid">
                  <label
                    v-for="asset in group.assets"
                    :key="asset.id"
                    class="asset-option"
                    :class="{
                      selected: selectedAssets[asset.id],
                      disabled: asset.state !== 'AVAILABLE',
                    }"
                  >
                    <input
                      type="checkbox"
                      :checked="Boolean(selectedAssets[asset.id])"
                      :disabled="asset.state !== 'AVAILABLE' || !detail.canCheckOut"
                      @change="toggleAsset(asset)"
                    />
                    <span>
                      <strong>设备 {{ assetNumber(asset.assetCode) }}</strong>
                      <small>序列号 {{ serialNumber(asset.serialNumber) }}</small>
                    </span>
                    <span class="asset-state">{{ assetStateLabel(asset.state) }}</span>
                  </label>
                </div>
                <small v-if="!groupAvailableAssets(group).length" class="muted">
                  当前没有可借实物。
                </small>
              </article>
            </div>
            <div v-if="detail.canCheckOut" class="checkout-bar">
              <div class="field">
                <label>应归还时间</label>
                <input :value="checkoutForm.dueAt" type="datetime-local" readonly />
              </div>
              <div class="field">
                <label>借出备注</label>
                <input v-model.trim="checkoutForm.notes" placeholder="选填" />
              </div>
              <button
                class="button"
                :disabled="actionLoading || !checkoutSelectionComplete"
                @click="checkout"
              >
                确认借出 {{ selectedAssetIds.length ? `(${selectedAssetIds.length})` : '' }}
              </button>
            </div>
          </section>

          <section v-if="detail.loans.length" class="field-section">
            <div class="section-heading">
              <div>
                <h3>借还记录</h3>
                <p>设备管理员逐件验收归还设备。</p>
              </div>
            </div>
            <div class="loan-list">
              <article v-for="loan in detail.loans" :key="loan.id" class="loan-row">
                <div class="loan-main">
                  <div>
                    <strong>{{ loan.equipmentName }} · 设备 {{ assetNumber(loan.assetCode) }}</strong>
                    <p>
                      借用人 {{ loan.borrowerName }}
                      · 经办人 {{ loan.checkedOutByName }}
                    </p>
                    <small>
                      借出 {{ formatDateTime(loan.checkedOutAt) }}
                      · 应归还 {{ formatDateTime(loan.dueAt) }}
                    </small>
                  </div>
                  <span class="status" :class="loan.status">
                    {{ loanStatusLabel(loan.status) }}
                  </span>
                </div>
                <div
                  v-if="['CHECKED_OUT', 'OVERDUE'].includes(loan.status) && detail.canCheckOut"
                  class="return-controls"
                >
                  <select v-model="returnConditions[loan.id]" aria-label="归还状态">
                    <option value="GOOD">完好</option>
                    <option value="DAMAGED">损坏</option>
                    <option value="MISSING">缺失</option>
                    <option value="INCOMPLETE">配件不全</option>
                  </select>
                  <input
                    v-if="returnConditions[loan.id] !== 'GOOD'"
                    v-model.trim="returnDescriptions[loan.id]"
                    placeholder="填写异常说明"
                  />
                  <button class="button secondary" :disabled="actionLoading" @click="returnLoan(loan.id)">
                    登记归还
                  </button>
                </div>
                <div v-else class="return-result">
                  <span>归还状态 {{ returnConditionLabel(loan.returnCondition) }}</span>
                  <span v-if="loan.issueDescription">{{ loan.issueDescription }}</span>
                </div>
              </article>
            </div>
          </section>

          <section v-if="detail.affectedReservations.length" class="field-section affected-panel">
            <div class="section-heading">
              <div>
                <h3>受影响的后续预约</h3>
                <p>异常或逾期设备保持不可借，请在资源管理中安排替代资源。</p>
              </div>
            </div>
            <div class="list">
              <div
                v-for="item in detail.affectedReservations"
                :key="`${item.applicationId}-${item.startsAt}`"
                class="list-row"
              >
                <div>
                  <strong>{{ item.title }}</strong>
                  <p>{{ item.ownerName }} · 需求 {{ item.quantity }} 件</p>
                </div>
                <span>{{ formatDateTime(item.startsAt) }} 至 {{ formatDateTime(item.endsAt) }}</span>
              </div>
            </div>
          </section>
        </div>

        <footer class="modal-footer field-modal-footer">
          <span class="muted">{{ detail.completionHint }}</span>
          <div class="actions">
            <button
              v-if="detail.canComplete"
              class="button success"
              :disabled="actionLoading"
              @click="completeActivity"
            >
              完成活动
            </button>
            <button class="button secondary" @click="detail = null">关闭</button>
          </div>
        </footer>
      </article>
    </div>

    <div
      v-if="selectionAlert"
      class="modal-backdrop selection-alert-backdrop"
      @click.self="selectionAlert = ''"
    >
      <article class="modal-card selection-alert-dialog">
        <header class="modal-header">
          <h2>设备选择提示</h2>
          <button class="icon-close" aria-label="关闭" @click="selectionAlert = ''">×</button>
        </header>
        <div class="modal-body">
          <p>{{ selectionAlert }}</p>
        </div>
        <footer class="modal-footer">
          <button class="button" @click="selectionAlert = ''">知道了</button>
        </footer>
      </article>
    </div>
  </section>
</template>

<style scoped>
.field-modal {
  width: min(1080px, calc(100vw - 36px));
  max-height: calc(100vh - 36px);
}

.field-summary {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px;
  padding: 16px;
  border-radius: 16px;
  background: #f5f7fb;
}

.field-summary div {
  display: grid;
  gap: 5px;
}

.field-summary span,
.muted,
.field-section p {
  color: #67748a;
}

.field-section {
  margin-top: 22px;
  padding-top: 22px;
  border-top: 1px solid #e8edf4;
}

.check-in-submit {
  justify-self: start;
  margin-top: 18px;
}

.section-heading {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 18px;
  margin-bottom: 14px;
}

.section-heading h3,
.field-section h3 {
  margin: 0 0 5px;
}

.equipment-handover-list,
.loan-list {
  display: grid;
  gap: 12px;
}

.handover-group {
  padding: 14px;
  border: 1px solid #e5eaf1;
  border-radius: 14px;
}

.handover-group > header,
.loan-main {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 14px;
}

.handover-group > header div {
  display: grid;
  gap: 4px;
}

.selection-count {
  color: #40516a;
  font-size: 13px;
  font-weight: 650;
  white-space: nowrap;
}

.asset-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(195px, 1fr));
  gap: 8px;
  max-height: 210px;
  margin-top: 12px;
  overflow: auto;
}

.asset-option {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 8px;
  padding: 10px;
  border: 1px solid #dfe6ef;
  border-radius: 11px;
  cursor: pointer;
}

.asset-option.selected {
  border-color: #2d6cdf;
  background: #eef4ff;
}

.asset-option.disabled {
  cursor: not-allowed;
  background: #f6f7f9;
  opacity: 0.72;
}

.asset-option span:nth-child(2) {
  display: grid;
  gap: 2px;
}

.asset-state {
  color: #67748a;
  font-size: 12px;
  white-space: nowrap;
}

.checkout-bar {
  display: grid;
  grid-template-columns: minmax(210px, 0.8fr) minmax(220px, 1fr) auto;
  align-items: end;
  gap: 12px;
  margin-top: 14px;
  padding: 14px;
  border-radius: 14px;
  background: #f5f7fb;
}

.loan-row {
  padding: 14px;
  border: 1px solid #e5eaf1;
  border-radius: 14px;
}

.loan-main p {
  margin: 5px 0;
}

.return-controls {
  display: grid;
  grid-template-columns: 150px minmax(200px, 1fr) auto;
  gap: 10px;
  margin-top: 12px;
}

.return-controls select,
.return-controls input {
  min-height: 42px;
  padding: 8px 10px;
  border: 1px solid #d8e0ea;
  border-radius: 9px;
  background: white;
}

.return-result {
  display: flex;
  gap: 14px;
  margin-top: 10px;
  color: #67748a;
  font-size: 13px;
}

.affected-panel {
  color: #8a4b00;
}

.compact-empty {
  padding: 18px;
}

.selection-alert-backdrop {
  z-index: 80;
}

.selection-alert-dialog {
  width: min(460px, 100%);
}

.selection-alert-dialog .modal-body {
  color: #40516a;
  line-height: 1.7;
}

.selection-alert-dialog .modal-footer {
  justify-content: flex-end;
}

.field-modal-footer {
  justify-content: space-between;
}

@media (max-width: 760px) {
  .field-summary,
  .checkout-bar,
  .return-controls {
    grid-template-columns: 1fr;
  }

  .field-modal-footer,
  .loan-main {
    align-items: stretch;
    flex-direction: column;
  }
}
</style>
