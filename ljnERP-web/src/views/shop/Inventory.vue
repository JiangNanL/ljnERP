<template>
  <div>
    <div v-if="counting" class="panel">
      <div class="bar">
        <select v-model="mode" @change="reset"><option>盘点</option><option>调整</option><option>期初</option></select>
        <select v-model="selected"><option :value="0">选择商品</option><option v-for="p in data.products.filter(p=>p.enabled)" :key="p.id" :value="p.id">{{caption(p)}} （{{p.qty}}）</option></select>
        <button @click="add">加入清单</button>
        <input class="grow" placeholder="盘点、调整必填原因" v-model="note">
      </div>
      <p class="hint">{{mode==='调整'?'正数调入，负数调出。调入填成本，调出填写在库编码。':'只处理清单内商品。整机每行一个编码，盘盈或期初入库时填写成本。'}}</p>
      <div v-for="(r,i) in rows" :key="i" class="count-row">
        <div class="bar">
          <strong>{{caption(r.p)}}</strong> 账面 {{r.p.qty}}
          <label>{{mode==='盘点'?'实盘':'数量'}} <input type="number" v-model.number="r.qty"></label>
          <label>入库单价 <input type="number" min="0" step=".01" v-model.number="r.price"></label>
          <button @click="rows.splice(i,1)">移除</button>
        </div>
        <textarea v-if="r.p.serial" v-model="r.raw" rows="3" placeholder="每行扫码一次，期初可填 主码,第二码"></textarea>
        <p v-if="mode==='盘点'">数量差 {{r.qty-r.p.qty}}　{{diff(r)}}</p>
      </div>
      <div class="bar"><button v-if="rows.length" class="primary" :disabled="shop.busy" @click="post">核对并确认{{mode}}</button></div>
    </div>
    <template v-else>
      <div class="tiles"><div>商品种类<b>{{list.length}}</b></div><div>库存数量<b>{{sum(list,p=>p.qty)}}</b></div><div>实际成本<b>{{yuan(sum(list,p=>p.cost))}}</b></div><div>参考售价估值<b>{{yuan(sum(list,p=>p.price*p.qty))}}</b></div></div>
      <div class="panel">
        <div class="bar">
          <input v-model.trim="q" class="grow" placeholder="扫描双码、商品名、型号、配置或备注">
          <template v-if="!warning"><label><input type="checkbox" v-model="empty"> 含无库存</label><label><input type="checkbox" v-model="low"> 只看低库存</label></template>
          <button @click="exportRows">导出当前库存</button>
        </div>
        <div class="scroll"><table>
          <thead><tr><th>商品 / 配置</th><th>在库</th><th>净售</th><th>预警线</th><th>参考进价</th><th>参考售价</th><th>实际成本</th><th>操作</th></tr></thead>
          <tbody v-for="p in list" :key="p.id">
            <tr><td>{{caption(p)}}</td><td :class="{warn:p.qty<=p.low}">{{p.qty}}</td><td>{{p.sold}}</td><td>{{p.low}}</td><td>{{yuan(p.buy)}}</td><td>{{yuan(p.price)}}</td><td>{{yuan(p.cost)}}</td>
              <td><button @click="opened=opened===p.id?0:p.id">明细</button> <button v-if="p.enabled" @click="shop.go('采购入库',{product:p.id})">补货</button></td>
            </tr>
            <tr v-if="opened===p.id || (exact && exact.product===p.id)"><td colspan="8" class="sub">
              <div class="bar" v-for="m in p.machines.filter(m=>!exact||m===exact)" :key="m.serial">
                <b>{{m.serial}}</b> {{m.alt}} {{m.note}} {{m.state}}　成本 {{yuan(m.cost)}}
                <button @click="trace(m.inbound)">入库 {{m.inbound}}</button><button v-if="m.outbound" @click="trace(m.outbound)">去向 {{m.outbound}}</button>
                <button @click="trace(m.serial)">全部流水</button>
              </div>
              <div v-if="!p.serial" v-for="l in p.lots" :key="l.id" class="bar"><button @click="trace(state.bills[l.bill].number)">{{state.bills[l.bill].number}}</button> 剩余 {{l.remaining}} × {{yuan(l.cost)}}</div>
            </td></tr>
          </tbody>
        </table></div>
        <div v-if="!list.length" class="hint">没有匹配商品</div>
      </div>
    </template>
  </div>
</template>
<script>
import common, { machineCode, key } from './ledger'
export default {
  mixins: [common], props: ['page', 'seed'],
  data: () => ({ mode: '盘点', rows: [], selected: 0, q: '', opened: 0, empty: false, low: false, note: '', request: key() }),
  computed: {
    counting () { return this.page === '盘点与调整' },
    warning () { return this.page === '库存预警' },
    exact () { return this.state.codes.get(machineCode(this.q)) },
    list () {
      const low = this.warning || this.low
      return (low ? this.shop.low : this.data.products).filter(p => {
        if (this.exact) return p.id === this.exact.product
        return (low || this.empty || p.qty > 0) && (this.match(this.q, this.caption(p)) ||
          p.machines.some(m => this.match(this.q, m.serial, m.alt, m.note)))
      })
    }
  },
  created () { this.q = this.seed.q || '' },
  methods: {
    trace (q) { this.shop.go('单据查询', { q }) },
    reset () { this.rows = []; this.note = ''; this.request = key() },
    add () {
      const p = this.state.products[this.selected]
      if (!p || (this.mode === '盘点' && this.rows.some(r => r.p.id === p.id))) return this.$message.warning('请选择未加入的商品')
      this.rows.push({ p, qty: this.mode === '盘点' ? p.qty : 1, price: p.buy, raw: '' })
    },
    codes (r) { return r.raw.split(/\r?\n/).map(machineCode).filter(Boolean) },
    before (r) { return r.p.machines.filter(m => m.state === '在库').map(m => m.serial) },
    diff (r) {
      if (!r.p.serial) return ''
      const old = this.before(r)
      const now = this.codes(r).map(s => (this.state.codes.get(s) || {}).serial || s)
      return '漏扫 ' + (old.filter(s => !now.includes(s)).join('、') || '无') +
        '　多扫 ' + (now.filter(s => !old.includes(s)).join('、') || '无') +
        '　重码 ' + (now.filter((s, i) => now.indexOf(s) !== i).join('、') || '无')
    },
    post () {
      const lines = []
      for (const r of this.rows) {
        const codes = this.codes(r)
        if (!Number.isInteger(r.qty) || (r.p.serial && codes.length !== Math.abs(r.qty))) return this.$message.warning('请核对实盘数量与扫码行数')
        const line = { product: r.p.id, qty: r.qty, price: r.price }
        if (this.mode === '盘点') lines.push({ ...line, expected: r.p.qty, expectedCodes: this.before(r), codes })
        else if (!r.p.serial) lines.push(line)
        else codes.forEach(s => {
          const [serial, alt] = s.split(/[,，]/)
          lines.push({ ...line, serial, alt, qty: Math.sign(r.qty) })
        })
      }
      this.$confirm({ title: '确认' + this.mode + '？', content: '将按清单更新库存，盘点漏扫的机器会记为盘亏。',
        onOk: async () => {
          const result = await this.shop.save('bill', { kind: this.mode, key: this.request, note: this.note, lines })
          if (result) this.shop.go('单据查询', { q: result.number })
        } })
    },
    exportRows () {
      this.excel('库存', [['商品', '在库', '净售', '实际成本', '在库序列号', '在库SN码'], ...this.list.map(p => {
        const ms = p.machines.filter(m => m.state === '在库')
        return [this.caption(p), p.qty, p.sold, p.cost, ms.map(m => m.serial).join(','), ms.map(m => m.alt || '').join(',')]
      })])
    }
  }
}
</script>
