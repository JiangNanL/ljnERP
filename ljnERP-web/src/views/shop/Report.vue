<template>
  <div>
    <div v-if="home" class="bar">
      <button class="primary" @click="shop.go('采购入库')">＋ 采购入库</button>
      <button class="primary" @click="shop.go('销售出库')">＋ 销售出库</button>
      <button @click="shop.go('退货单')">办理退货</button><span class="grow"></span>
      <input placeholder="扫描机器码查库存" v-model.trim="scan" @keyup.enter="shop.go('库存查询',{q:scan})">
    </div>
    <div v-else class="bar">
      <button v-for="a in periods" :key="a" @click="period(a)">{{a}}</button>
      <input type="date" v-model="from"> 至 <input type="date" v-model="to"><span class="grow"></span><button @click="csv">导出 CSV</button>
    </div>
    <div class="tiles" v-if="home">
      <div>今日净销售额<b>{{yuan(today.sales)}}</b>毛利 {{yuan(today.profit)}}</div>
      <div>本月净销售额<b>{{yuan(month.sales)}}</b>毛利 {{yuan(month.profit)}}</div>
      <div>本月净采购额<b>{{yuan(month.purchases)}}</b>在售 {{data.products.filter(p=>p.enabled).length}} 种</div>
      <div>库存总成本<b>{{yuan(sum(data.products,p=>p.cost))}}</b>在库 {{sum(data.products,p=>p.qty)}} 件</div>
    </div>
    <div class="tiles" v-else>
      <div>净销售额<b>{{yuan(total.sales)}}</b>{{total.orders}} 单　净售 {{total.units}} 件</div>
      <div>净成本<b>{{yuan(total.cost)}}</b>净采购 {{yuan(total.purchases)}}</div>
      <div>毛利<b>{{yuan(total.profit)}}</b>毛利率 {{total.rate}}</div>
      <div>购销差额<b>{{yuan(total.sales-total.purchases)}}</b>含未收款，非现金流</div>
    </div>
    <div v-if="home" class="panel">
      <h3>近 30 天净销售趋势</h3>
      <div class="trend">
        <div v-for="r in trend" :key="r.day" :title="r.day+' '+yuan(r.sales)">
          <i :style="{height: Math.max(2,Math.abs(r.sales)/peak*108)+'px'}" :class="{negative:r.sales<0}"></i>
          <small>{{r.day.slice(8)}}</small>
        </div>
      </div>
      <p class="hint">单位为元，红色表示净退货。悬停查看当天净额。</p>
    </div>
    <div v-else class="panel">
      <h3>按日明细</h3>
      <div class="scroll"><table><thead><tr><th v-for="h in columns" :key="h">{{h}}</th></tr></thead>
        <tbody><tr v-for="r in daily" :key="r.day"><td>{{r.day}}</td><td>{{yuan(r.sales)}}</td><td>{{yuan(r.cost)}}</td><td>{{yuan(r.profit)}}</td><td>{{r.rate}}</td><td>{{r.orders}}</td><td>{{r.units}}</td><td>{{yuan(r.purchases)}}</td></tr></tbody>
      </table></div><p v-if="!daily.length" class="hint">所选期间没有购销记录</p>
    </div>
    <div class="split">
      <div class="panel" v-if="home && data.settings.alert">
        <div class="bar"><h3 class="grow">低库存商品（{{shop.low.length}}）</h3><button @click="shop.go('库存预警')">查看全部</button></div>
        <table><tbody><tr v-for="p in shop.low.slice(0,8)" :key="p.id"><td>{{caption(p)}}</td><td class="warn">{{p.qty}} / {{p.low}}</td>
          <td><button @click="shop.go('采购入库',{product:p.id})">补货</button></td></tr></tbody></table>
        <p v-if="!shop.low.length" class="hint">暂无低库存商品</p>
      </div>
      <div class="panel" v-if="!home"><h3>热销前 20</h3><table><thead><tr><th>商品</th><th>净售</th><th>销售额</th><th>毛利</th></tr></thead>
        <tbody><tr v-for="r in top" :key="r.id"><td>{{caption(state.products[r.id])}}</td><td>{{r.qty}}</td><td>{{yuan(r.sales)}}</td><td>{{yuan(r.profit)}}</td></tr></tbody></table></div>
      <div class="panel"><h3>{{home?'最近单据':'最近销售单'}}</h3>
        <table><tbody><tr v-for="b in recent" :key="b.id"><td><button @click="shop.go('单据查询',{q:b.number})">{{b.number}}</button></td>
          <td>{{b.kind}}　{{status[b.status]}}</td><td>{{b.status==='0'?'—':yuan(b.amount)}}</td></tr></tbody></table>
        <p v-if="!recent.length" class="hint">暂无单据</p>
      </div>
    </div>
  </div>
</template>
<script>
import common, { download, sign, status } from './ledger'
import dayjs from 'dayjs'
export default {
  mixins: [common], props: ['page'],
  data: () => ({ from: '', to: '', scan: '', status, periods: ['今天', '近7天', '本月', '上月', '今年', '全部'],
    columns: ['日期', '净销售额', '净成本', '毛利', '毛利率', '销售单数', '净售件数', '净采购额'] }),
  created () { this.period('本月') },
  computed: {
    home () { return this.page === '经营概览' },
    posted () { return this.data.bills.filter(b => b.status === '1' && Object.prototype.hasOwnProperty.call(sign, b.kind)) },
    today () { return this.metrics(this.posted.filter(b => b.day === this.date())) },
    month () { return this.metrics(this.posted.filter(b => b.day.startsWith(this.date().slice(0, 7)))) },
    range () { return this.posted.filter(b => (!this.from || b.day >= this.from) && (!this.to || b.day <= this.to)) },
    recent () { return (this.home ? this.data.bills : this.range.filter(b => b.kind === '销售')).slice(0, 8) },
    total () { return this.metrics(this.range) },
    daily () {
      const days = {}
      this.range.forEach(b => { (days[b.day] || (days[b.day] = [])).push(b) })
      return Object.keys(days).sort().reverse().map(day => ({ day, ...this.metrics(days[day]) }))
    },
    trend () {
      return Array.from({ length: 30 }, (_, i) => {
        const day = this.date(dayjs().subtract(29 - i, 'day'))
        return { day, sales: this.metrics(this.posted.filter(b => b.day === day)).sales }
      })
    },
    peak () { return Math.max(1, ...this.trend.map(r => Math.abs(r.sales))) },
    top () {
      const grouped = {}
      this.range.filter(b => sign[b.kind]).forEach(b => b.items.forEach(i => {
        const row = grouped[i.product] || (grouped[i.product] = { id: i.product, qty: 0, sales: 0, profit: 0 })
        const count = sign[b.kind] * i.qty
        row.qty += count
        row.sales += count * i.price
        row.profit += count * (i.price - i.cost)
      }))
      return Object.values(grouped).filter(r => r.qty > 0).sort((a, b) => b.qty - a.qty).slice(0, 20)
    }
  },
  methods: {
    period (name) {
      const now = dayjs(), prev = now.subtract(1, 'month')
      const starts = { 今天: now, 近7天: now.subtract(6, 'day'), 本月: now.startOf('month'), 上月: prev.startOf('month'), 今年: now.startOf('year') }
      this.from = starts[name] ? this.date(starts[name]) : ''
      this.to = starts[name] ? this.date(name === '上月' ? prev.endOf('month') : now) : ''
    },
    csv () {
      const rows = [this.columns, ...this.daily.map(r => [r.day, r.sales, r.cost, r.profit, r.rate, r.orders, r.units, r.purchases])]
      download(new Blob(['\ufeff' + rows.map(r => r.join(',')).join('\r\n')], { type: 'text/csv;charset=utf-8' }), '经营报表.csv')
    }
  }
}
</script>
