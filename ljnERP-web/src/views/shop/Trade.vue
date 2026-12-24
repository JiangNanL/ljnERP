<template>
  <div class="panel">
    <div class="bar">
      <strong>{{party}}</strong>
      <select v-model="bill.contact"><option :value="0">选择{{party}}</option><option v-for="c in options" :key="c.id" :value="c.id">{{c.name}} {{c.phone}}</option></select>
      <Catalog inline :page="party" @saved="bill.contact=$event"/>
      <input class="grow" placeholder="整单备注" v-model.trim="bill.note">
    </div>
    <div class="bar">
      <input ref="scan" class="grow" placeholder="搜商品、配置、备注或扫描任一码后回车" v-model="q" @keyup.enter="scan">
      <select :value="0" @change="choose($event)">
        <option value="0">选择商品（{{choices.length}}）</option>
        <option v-for="p in choices" :key="p.id" :value="p.id">{{caption(p)}}　库存 {{p.qty}}</option>
      </select>
      <Catalog v-if="!sale" inline page="商品管理" @saved="add($event)"/>
    </div>
    <div class="scroll"><table>
      <thead><tr><th>商品</th><th>序列号</th><th>SN 码</th><th>数量</th><th>{{sale?'售价':'进价'}}</th><th>小计</th><th v-if="sale">预计毛利</th><th>备注</th><th></th></tr></thead>
      <tbody><tr v-for="(l,i) in bill.lines" :key="i">
        <td>{{caption(state.products[l.product])}}</td>
        <template v-if="state.products[l.product].serial">
          <td><input ref="serial" v-model.trim="l.serial" :readonly="sale" @keyup.enter="nextUnit(l)"></td>
          <td><input v-model.trim="l.alt" :readonly="sale" placeholder="选填" @keyup.enter="nextUnit(l)"></td>
        </template>
        <template v-else><td>—</td><td>—</td></template>
        <td><input type="number" min="1" step="1" v-model.number="l.qty" :disabled="state.products[l.product].serial"></td>
        <td><input type="number" min="0" step="0.01" v-model.number="l.price"></td>
        <td>{{yuan(l.price*l.qty)}}</td><td v-if="sale">{{yuan(profits[i])}}</td>
        <td><input v-model.trim="l.note"></td><td><button @click="bill.lines.splice(i,1)">移除</button></td>
      </tr></tbody>
    </table></div>
    <p class="hint" v-if="!bill.lines.length">{{sale?'扫在库机器的任一码即可添加。也可先搜商品，再选具体机器。':'选择商品后录入序列号。回车继续录入同款，空白尾行不会提交。'}}</p>
    <div class="bar summary">
      <strong>合计 {{yuan(total)}}</strong>
      <template v-if="sale"><span>预计毛利 {{yuan(sum(profits,n=>n))}}</span>
        <label>已收 <input type="number" min="0" step="0.01" v-model.number="paid" :placeholder="String(total)"></label>
        <span>未收 {{yuan(total-received)}}</span>
      </template>
      <span class="grow"></span>
      <button @click="clear">清空</button>
      <button :disabled="shop.busy" @click="submit(true)">保存草稿</button>
      <button :disabled="shop.busy" class="primary" @click="submit(false)">确认{{sale?'出库':'入库'}}</button>
    </div>
    <a-modal v-if="pick" visible title="选择在库机器" :footer="null" @cancel="pick=null">
      <div v-for="m in pick.machines.filter(m=>m.state==='在库')" :key="m.serial" class="bar">
        <span class="grow">{{m.serial}}　{{m.alt}}　{{m.note}}</span>{{yuan(m.cost)}}
        <a-button @click="add(m.product,m);pick=null">选择</a-button>
      </div>
    </a-modal>
  </div>
</template>
<script>
import common, { key, machineCode } from './ledger'
import Catalog from './Catalog'
export default {
  mixins: [common], components: { Catalog }, props: ['page', 'seed'],
  data: () => ({ q: '', paid: '', pick: null, bill: { lines: [] } }),
  computed: {
    sale () { return this.page === '销售出库' },
    party () { return this.sale ? '客户' : '供应商' },
    options () { return this.data.contacts.filter(c => c.type === this.party && c.enabled) },
    choices () {
      return this.data.products.filter(p => p.enabled && (!this.sale || p.qty > 0) &&
        (this.match(this.q, this.caption(p)) || p.machines.some(m => this.match(this.q, m.serial, m.alt, m.note))))
    },
    active () { return this.bill.lines.filter(l => !this.state.products[l.product].serial || l.serial || l.alt || l.note) },
    total () { return this.sum(this.active, l => l.price * l.qty) },
    received () { return this.paid === '' ? this.total : Number(this.paid) },
    profits () {
      const used = {}
      return this.bill.lines.map(l => {
        const p = this.state.products[l.product]
        if (p.serial) {
          const m = this.state.codes.get(machineCode(l.serial))
          return m ? this.round(l.price - m.cost) : 0
        }
        let need = l.qty, cost = 0
        for (const lot of p.lots) {
          const qty = Math.min(need, lot.remaining - (used[lot.id] || 0))
          cost += qty * lot.cost
          used[lot.id] = (used[lot.id] || 0) + qty
          need -= qty
        }
        return this.round(l.qty * l.price - cost)
      })
    }
  },
  created () {
    this.clear()
    if (this.seed.product) this.add(this.seed.product)
    if (this.seed.draft) {
      this.bill = JSON.parse(this.seed.draft.draft_json)
      this.bill.version = this.seed.draft.version
      this.paid = this.bill.paid
    }
  },
  methods: {
    clear () {
      const guest = this.options.find(c => c.fixed)
      this.bill = { key: key(), kind: this.sale ? '销售' : '采购', contact: guest ? guest.id : 0, note: '', lines: [], version: 0 }
      this.paid = this.q = ''
    },
    choose (e) { this.add(Number(e.target.value)); e.target.value = '0' },
    nextUnit (l) {
      if (!this.sale && l.serial) this.add(l.product)
    },
    add (id, machine) {
      const p = this.state.products[id]
      if (!p) return
      if (this.sale && p.serial && !machine) { this.pick = p; return }
      if (machine && this.bill.lines.some(l => l.serial === machine.serial)) return this.$message.warning('同一台机器已在单据中')
      this.bill.lines.push({ product: id, serial: machine ? machine.serial : '', alt: machine ? machine.alt : '', price: this.sale ? p.price : p.buy, qty: 1, note: '' })
      this.q = ''
      this.$nextTick(() => {
        const refs = this.$refs.serial
        if (!this.sale && p.serial && refs) refs[refs.length - 1].focus()
        else this.$refs.scan.focus()
      })
    },
    scan () {
      const m = this.state.codes.get(machineCode(this.q))
      if (m) {
        if (!this.sale || m.state !== '在库') return this.$message.warning(m.state + ' ' + (m.outbound || m.inbound))
        this.add(m.product, m)
      } else if (this.choices.length === 1) this.add(this.choices[0].id)
      else this.$message.info('请从匹配商品中选择')
    },
    async submit (draft) {
      const lines = this.active
      if (!lines.length || !this.bill.contact || lines.some(l => !Number.isInteger(l.qty) || l.qty < 1 || l.price === '' || l.price < 0 || (this.state.products[l.product].serial && !l.serial))) return this.$message.warning('请选择往来单位并检查数量、金额和序列号')
      const result = await this.shop.save('bill', { ...this.bill, lines, draft, paid: this.sale ? this.received : 0 })
      if (result) this.shop.go('单据查询', { q: result.number })
    }
  }
}
</script>
