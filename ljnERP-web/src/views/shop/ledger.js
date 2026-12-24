import dayjs from 'dayjs'

export const yuan = n => '¥' + Number(n || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
export const round = x => Math.round((Number(x) + Number.EPSILON) * 100) / 100
export const sum = (rows, fn) => round(rows.reduce((v, row) => v + fn(row), 0))
export const date = value => dayjs(value).format('YYYY-MM-DD')
export const fmt = value => dayjs(value).format('YYYY-MM-DD HH:mm')
export const caption = p => [p.name, p.brand, p.model, p.spec].filter(Boolean).join(' / ')
export const match = (q, ...values) => !q || values.join(' ').toLowerCase().includes(q.trim().toLowerCase())
export const key = () => Array.from(crypto.getRandomValues(new Uint8Array(16)), i => i.toString(16).padStart(2, '0')).join('')
export const status = { '0': '草稿', '1': '已确认', '8': '已作废' }
export const kinds = ['采购', '销售', '销退', '采退', '期初', '调整', '盘点']
export const sign = { '销售': 1, '销退': -1, '采购': 0, '采退': 0 }
export const machineCode = s => (s || '').trim().toUpperCase()

export function ledger (data) {
  const products = {}, contacts = {}, bills = {}, codes = new Map()
  data.settings.alert = !!Number(data.settings.alert)
  data.products.forEach(p => {
    p.enabled = !!Number(p.enabled)
    p.serial = !!Number(p.serial)
    p.machines = []
    p.lots = []
    p.cost = p.sold = 0
    products[p.id] = p
  })
  data.contacts.forEach(c => {
    c.enabled = !!Number(c.enabled)
    contacts[c.id] = c
  })
  data.bills.forEach(b => {
    b.day = date(b.posted || b.created)
    b.items = []
    b.party = contacts[b.contact] || {}
    bills[b.id] = b
  })
  data.machines.forEach(m => {
    codes.set(m.serial, m)
    if (m.alt) codes.set(m.alt, m)
    products[m.product].machines.push(m)
  })
  data.items.forEach(i => {
    const b = bills[i.bill], p = products[i.product]
    b.items.push(i)
    if (b.status !== '1') return
    if (i.remaining > 0) {
      p.lots.push(i)
      p.cost = round(p.cost + i.remaining * i.cost)
    }
    p.sold += (sign[b.kind] || 0) * i.qty
  })
  return { data, products, contacts, bills, codes }
}

export function metrics (list) {
  const result = { sales: 0, cost: 0, profit: 0, purchases: 0, units: 0, orders: 0 }
  list.forEach(b => {
    if (b.status !== '1') return
    const s = sign[b.kind]
    if (s) {
      result.sales += s * b.amount
      result.cost += s * sum(b.items, i => i.qty * i.cost)
      result.units += s * sum(b.items, i => i.qty)
      if (s > 0) result.orders++
    }
    if (b.kind === '采购' || b.kind === '采退') result.purchases += (b.kind === '采购' ? 1 : -1) * b.amount
  })
  result.cost = round(result.cost)
  result.sales = round(result.sales)
  result.purchases = round(result.purchases)
  result.profit = round(result.sales - result.cost)
  result.rate = result.sales > 0 ? (result.profit * 100 / result.sales).toFixed(2) + '%' : '—'
  return result
}

export function download (blob, name) {
  const link = document.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = name
  link.click()
  setTimeout(() => URL.revokeObjectURL(link.href), 1000)
}

export async function excel (name, rows) {
  const Excel = await import(/* webpackChunkName: "spreadsheet" */ 'exceljs/dist/exceljs.min.js')
  const book = new (Excel.default || Excel).Workbook()
  const sheet = book.addWorksheet(name)
  sheet.addRows(rows)
  sheet.columns.forEach(c => { c.width = 22 })
  sheet.getRow(1).font = { bold: true }
  download(new Blob([await book.xlsx.writeBuffer()]), name + '.xlsx')
}

export default {
  inject: ['shop'],
  computed: {
    state () { return this.shop.state },
    data () { return this.state.data }
  },
  methods: { yuan, round, sum, caption, fmt, date, match, excel, metrics }
}
