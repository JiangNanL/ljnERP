<template>
  <div>
    <div class="panel">
      <div class="bar">
        <select v-if="!sales" v-model="kind" @change="reset">
          <option v-if="!back" value="">全部类型</option>
          <option v-for="k in back?['销售','采购']:kinds" :key="k" :value="k">{{k}}{{back?'退货':''}}</option>
        </select>
        <select v-if="!sales && !back" v-model="filter"><option value="">全部状态</option><option v-for="(s,k) in status" :key="k" :value="k">{{s}}</option></select>
        <input type="date" v-model="from"> 至 <input type="date" v-model="to">
        <input class="grow" v-model="q" placeholder="单号、客户、电话、型号、双码">
        <label v-if="sales"><input type="checkbox" v-model="deduct"> 汇总扣除退货</label>
        <button v-if="!back" @click="exportRows">导出明细</button>
      </div>
      <template v-if="sales">
        <p>明细 {{details.length}} 条　销售 {{saleOrders}} 单　数量 {{sum(details,r=>signed(r)*r.i.qty)}}　销售额 {{yuan(sum(details,r=>signed(r)*r.i.qty*r.i.price))}}</p>
        <div class="scroll"><table>
          <thead><tr><th>日期</th><th>单号</th><th>客户</th><th>商品</th><th>序列号 / SN</th><th>数量</th><th>单价</th><th>金额</th><th>退货</th><th>备注</th></tr></thead>
          <tbody><tr v-for="r in details" :key="r.i.id"><td>{{r.b.day}}</td><td><button @click="open(r.b)">{{r.b.number}}</button></td>
            <td>{{r.b.party.name}}</td><td>{{caption(state.products[r.i.product])}}</td><td>{{r.i.serial}} {{r.i.alt}}</td><td>{{r.i.qty}}</td><td>{{yuan(r.i.price)}}</td>
            <td>{{yuan(r.i.price*r.i.qty)}}</td><td>{{r.b.kind==='销退'?'销退':r.i.returned}}</td><td>{{r.i.note}}</td></tr></tbody>
        </table></div>
      </template>
      <div v-else class="scroll"><table>
        <thead><tr><th>时间</th><th>单号</th><th>类型</th><th>状态</th><th>往来单位</th><th>金额</th><th>经手人</th><th>操作</th></tr></thead>
        <tbody><tr v-for="b in list" :key="b.id">
          <td>{{fmt(b.posted||b.created)}}</td><td>{{b.number}}</td><td>{{b.kind}}</td><td>{{status[b.status]}}</td><td>{{b.party.name}}</td>
          <td>{{b.status==='0'?'—':yuan(b.amount)}}</td><td>{{b.operator}}</td>
          <td><button v-if="b.status==='0'" @click="shop.go(b.kind==='销售'?'销售出库':'采购入库',{draft:b})">继续编辑</button>
            <button v-else @click="open(b)">{{back?'选择原单':'明细'}}</button></td>
        </tr></tbody>
      </table></div>
      <p class="hint" v-if="!list.length">没有符合条件的单据</p>
    </div>
    <div class="panel receipt" v-if="current">
      <div class="bar"><h3>{{data.settings.name}}　{{current.kind}}单</h3><span>{{status[current.status]}}</span><span class="grow"></span>
        <button v-if="!back" @click="print">打印客户联</button>
        <button v-if="!back && current.status==='1'" class="danger" @click="cancel">作废</button>
        <button @click="reset">关闭</button>
      </div>
      <p>{{current.number}}　{{fmt(current.posted)}}　{{current.party.name}}　经手人 {{current.operator}}　{{current.note}}</p>
      <p v-if="current.original_no">关联单号 {{current.original_no}}</p><p v-if="current.reason">作废原因 {{current.reason}}</p>
      <div class="scroll"><table>
        <thead><tr><th>商品</th><th>序列号 / SN</th><th>数量</th><th>单价</th><th>金额</th><th>备注</th><th class="private">实际成本</th><th v-if="back">可退</th><th v-if="back">本次退</th></tr></thead>
        <tbody><tr v-for="i in current.items" :key="i.id">
          <td>{{caption(state.products[i.product])}}</td><td>{{i.serial}} {{i.alt}}</td><td>{{i.qty}}</td><td>{{yuan(i.price)}}</td><td>{{yuan(i.qty*i.price)}}</td><td>{{i.note}}</td><td class="private">{{yuan(i.cost*i.qty)}}</td>
          <td v-if="back">{{limit(i)}}</td><td v-if="back"><input type="number" min="0" :max="limit(i)" :disabled="!limit(i)" v-model.number="returns[i.id]"></td>
        </tr></tbody>
      </table></div>
      <p>合计 {{yuan(current.amount)}}　<span v-if="current.kind==='销售'">原实收 {{yuan(current.paid)}}　未收 {{yuan(current.debt)}}</span>
        <span v-if="current.kind==='销退'">待退 {{yuan(current.refund)}}</span></p>
      <div v-if="back" class="bar"><strong>退货额 {{yuan(refund)}}</strong><span v-if="kind==='销售'">抵欠 {{yuan(Math.min(refund,current.debt))}}　待退 {{yuan(Math.max(0,refund-current.debt))}}</span>
        <input v-model="note" placeholder="退货备注"><button :disabled="shop.busy||!selected.length" class="primary" @click="submit">确认退货</button>
      </div>
      <p>{{data.settings.footer}}</p>
    </div>
  </div>
</template>
<script>
import dayjs from 'dayjs'
import common, { kinds, status, key } from './ledger'
export default {
  mixins: [common], props: ['page', 'seed'],
  data () {
    return { kinds, status, q: this.seed.q || '', from: '', to: '', kind: '', filter: '', deduct: true, id: null, returns: {}, note: '', request: '' }
  },
  computed: {
    sales () { return this.page === '销售查询' },
    back () { return this.page === '退货单' },
    current () { return this.state.bills[this.id] },
    list () {
      return this.data.bills.filter(b => {
        if ((this.from && b.day < this.from) || (this.to && b.day > this.to)) return false
        if ((this.back || this.sales) && b.status !== '1') return false
        if (this.sales && !['销售', '销退'].includes(b.kind)) return false
        if (this.filter && this.filter !== b.status) return false
        if (this.kind && b.kind !== this.kind) return false
        return this.matches(b) || b.items.some(i => this.matchLine(i))
      })
    },
    details () {
      const rows = []
      this.list.forEach(b => b.items.forEach(i => {
        if (!this.sales || this.matches(b) || this.matchLine(i)) rows.push({ b, i })
      }))
      return rows
    },
    saleOrders () { return this.list.filter(b => b.kind === '销售').length },
    selected () { return this.current.items.filter(i => this.returns[i.id] > 0) },
    refund () { return this.sum(this.selected, i => i.price * this.returns[i.id]) }
  },
  created () {
    if (this.sales) {
      this.from = this.date(dayjs().subtract(29, 'day'))
      this.to = this.date()
    }
    if (this.back) this.kind = '销售'
    if (this.seed.q && this.list.length === 1 && this.list[0].status !== '0') this.open(this.list[0])
  },
  methods: {
    matches (b) { return this.match(this.q, b.number, b.party.name, b.party.phone, b.note) },
    matchLine (i) { return this.match(this.q, i.serial, i.alt, i.note, this.caption(this.state.products[i.product])) },
    signed (r) { return r.b.kind === '销售' ? 1 : (this.deduct ? -1 : 0) },
    reset () { this.id = null; this.returns = {}; this.note = ''; this.request = key() },
    open (b) {
      this.reset()
      this.id = b.id
      b.items.forEach(i => this.$set(this.returns, i.id, 0))
      this.$nextTick(() => this.$el.querySelector('.receipt').scrollIntoView({ block: 'nearest' }))
    },
    limit (i) { return this.kind === '采购' ? i.remaining : i.qty - i.returned },
    async submit () {
      if (this.current.items.some(i => !Number.isInteger(this.returns[i.id]) || this.returns[i.id] < 0 || this.returns[i.id] > this.limit(i))) return this.$message.warning('请检查可退数量')
      const lines = this.selected.map(i => ({ product: i.product, source: i.id, serial: i.serial, qty: this.returns[i.id] }))
      const result = await this.shop.save('bill', { key: this.request, kind: this.kind === '销售' ? '销退' : '采退', original: this.id, note: this.note, lines })
      if (result) this.shop.go('单据查询', { q: result.number })
    },
    async cancel () {
      const reason = window.prompt('作废将撤回该单库存与金额，请填写原因')
      if (reason && reason.trim()) await this.shop.save('bill/' + this.id + '/void', { reason })
    },
    print () { window.print() },
    exportRows () {
      this.excel(this.page, [['日期', '单号', '状态', '类型', '往来单位', '商品', '序列号', 'SN码', '数量', '单价', '金额', '备注'],
        ...this.details.map(({ b, i }) => [b.day, b.number, status[b.status], b.kind, b.party.name, this.caption(this.state.products[i.product]), i.serial, i.alt, i.qty, i.price, this.round(i.qty * i.price), i.note])])
    }
  }
}
</script>
