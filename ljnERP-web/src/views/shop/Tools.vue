<template>
  <div>
    <template v-if="page==='核价表'">
      <div class="panel receipt">
        <div class="bar"><h3>电脑核价表</h3><input class="grow" v-model="quote.title" placeholder="核价名称">
          <button @click="clearQuote">清空</button><button @click="print">打印</button><button class="primary" @click="saveQuote">保存核价</button>
        </div>
        <table><thead><tr><th>配件与型号</th><th>数量</th><th>预计转售单价</th><th>小计</th><th></th></tr></thead>
          <tbody><tr v-for="(p,i) in quote.parts" :key="i"><td><input v-model.trim="p.name" placeholder="配件名称"></td><td><input v-model.number="p.qty" type="number" min="1"></td>
            <td><input v-model.number="p.price" type="number" min="0" step=".01"></td><td>{{yuan(p.qty*p.price)}}</td><td><button @click="quote.parts.splice(i,1)">移除</button></td></tr></tbody>
        </table>
        <div class="bar summary"><button @click="quote.parts.push({name:'',qty:1,price:0})">＋ 配件</button>
          <label>回收出价 <input type="number" v-model.number="quote.bid" min="0" step=".01"></label>
          <label>费用 <input type="number" v-model.number="quote.fee" min="0" step=".01"></label>
          <span>转售 {{yuan(value)}}</span><strong>预估利润 {{yuan(value-quote.bid-quote.fee)}}</strong>
        </div>
      </div>
      <div class="panel"><h3>核价历史</h3>
        <div class="bar" v-for="r in data.quotes" :key="r.id"><span>{{fmt(r.created)}}</span><span class="grow">{{JSON.parse(r.details).title}}</span><button @click="quote=JSON.parse(r.details)">调取</button></div>
        <p class="hint">核价不会变更库存或写入经营报表。</p>
      </div>
    </template>
    <template v-else-if="page==='数据导入导出'">
      <div class="panel">
        <h3>Excel 导入</h3>
        <div class="bar"><select v-model="mode" @change="reset"><option>商品</option><option>期初库存</option></select>
          <button @click="templateFile">下载模板</button><input :key="mode" type="file" accept=".xlsx" @change="preview">
          <button :disabled="!rows.length||errors.length>0||shop.busy" class="primary" @click="commit">确认导入 {{rows.length}} 行</button></div>
        <p class="hint">{{mode==='商品'?'整机列填“是”或“否”，单价与阈值请填数字。':'请使用已导出的商品编号。整机每行一台，编码列请用文本格式。期初只增加库存，不计采购额。'}}</p>
        <div v-if="errors.length" class="error">{{errors.join('　')}}</div>
        <div class="scroll" v-if="previewRows.length"><table><thead><tr><th>行</th><th v-for="h in headers" :key="h">{{h}}</th></tr></thead>
          <tbody><tr v-for="r in previewRows" :key="r.index"><td>{{r.index}}</td><td v-for="(v,i) in r.fields" :key="i">{{v}}</td></tr></tbody></table></div>
      </div>
      <div class="panel"><h3>导出</h3><div class="bar">
        <button @click="exportProducts">商品列表</button><button @click="shop.go('库存查询')">按库存条件导出</button><button @click="shop.go('单据查询')">按单据条件导出</button>
      </div></div>
    </template>
    <template v-else>
      <div class="panel"><h3>门店与打印</h3><div class="shop-form">
        <label>店名<input v-model.trim="form.name" maxlength="50"></label>
        <label>打印页脚<input v-model="form.footer" maxlength="500"></label>
        <label><input type="checkbox" v-model="form.alert"> 首页库存预警</label>
        <button class="primary" @click="shop.save('settings',form)">保存设置</button>
      </div></div>
      <div class="panel"><h3>数据备份</h3><button :disabled="!data.backupReady" @click="backup">下载最近备份</button>
        <p v-if="!data.backupReady" class="hint">未找到备份文件。请在服务端配置 SHOP_BACKUP_FILE 指向本店的 MySQL 备份。</p>
      </div>
      <div class="panel"><h3>店主密码</h3><div class="bar">
        <input type="password" autocomplete="current-password" v-model="oldPwd" placeholder="原密码">
        <input type="password" autocomplete="new-password" v-model="newPwd" placeholder="新密码">
        <button @click="password">修改并退出</button>
      </div></div>
    </template>
  </div>
</template>
<script>
import common, { key, download, machineCode } from './ledger'
import { axios } from '@/utils/request'
import md5 from 'md5'

const products = ['名称', '品牌', '型号', '配置', '分类', '单位', '整机', '预警线', '参考进价', '参考售价']
const initial = ['商品编号', '数量', '期初单价', '序列号', 'SN码']
const money = n => n !== '' && Number.isFinite(+n) && +n >= 0 && Math.abs(n * 100 - Math.round(n * 100)) < 0.00001

export default {
  mixins: [common], props: ['page'],
  data: () => ({ quote: {}, form: {}, oldPwd: '', newPwd: '', mode: '商品', errors: [], rows: [], previewRows: [], request: '' }),
  computed: {
    value () { return this.sum(this.quote.parts, p => p.qty * p.price) },
    headers () { return this.mode === '商品' ? products : initial }
  },
  created () { this.form = { ...this.data.settings }; this.clearQuote() },
  methods: {
    clearQuote () {
      this.quote = { title: '', bid: 0, fee: 0, parts: ['CPU', '主板', '显卡', '内存', '硬盘', '电源', '机箱'].map(name => ({ name, qty: 1, price: 0 })) }
    },
    print () { window.print() },
    saveQuote () {
      if (this.quote.parts.some(p => !Number.isInteger(p.qty) || !money(p.price))) return this.$message.warning('请检查配件数量和价格')
      this.shop.save('quote', this.quote)
    },
    reset () { this.rows = []; this.errors = []; this.previewRows = []; this.request = key() },
    templateFile () { this.excel(this.mode + '模板', [this.headers]) },
    exportProducts () {
      this.excel('商品列表', [['商品编号', ...products], ...this.data.products.map(p =>
        [p.id, p.name, p.brand, p.model, p.spec, p.category, p.unit, p.serial ? '是' : '否', p.low, p.buy, p.price])])
    },
    async preview (e) {
      this.reset()
      const file = e.target.files[0]
      e.target.value = ''
      if (!file) return
      const token = this.request
      try {
        const Excel = await import(/* webpackChunkName: "spreadsheet" */ 'exceljs/dist/exceljs.min.js')
        const book = new (Excel.default || Excel).Workbook()
        await book.xlsx.load(await file.arrayBuffer())
        if (this.request !== token) return
        const sheet = book.worksheets[0]
        if (!this.headers.every((h, i) => sheet.getRow(1).getCell(i + 1).text.trim() === h)) throw new Error('表头不匹配，请使用模板')
        const seen = new Set(this.state.codes.keys())
        const names = new Set(this.data.products.map(p => [p.name, p.brand, p.model, p.spec].join('|').toUpperCase()))
        sheet.eachRow((row, index) => {
          if (index === 1) return
          const fields = this.headers.map((_, i) => row.getCell(i + 1).text.trim())
          if (!fields.some(Boolean)) return
          this.previewRows.push({ index, fields })
          if (this.mode === '商品') {
            const [name, brand, model, spec, category, unit, serial, low, buy, price] = fields
            const k = [name, brand, model, spec].join('|').toUpperCase()
            if (!name || !unit || !['是', '否'].includes(serial) || !/^\d+$/.test(low) || !money(buy) || !money(price) || names.has(k)) this.errors.push('第' + index + '行：信息缺失、价格有误或重复商品')
            names.add(k)
            this.rows.push({ name, brand, model, spec, category, unit, serial: serial === '是', low: +low, buy: +buy, price: +price })
          } else {
            const [product, qty, price, serial, alt] = fields
            const p = this.state.products[product]
            if (!p || !p.enabled || !Number.isInteger(+qty) || +qty <= 0 || !money(price) ||
                (p.serial ? +qty !== 1 || !serial : serial || alt)) this.errors.push('第' + index + '行：请检查商品编号、数量、价格与编码')
            ;[serial, alt].filter(Boolean).map(machineCode).forEach(c => {
              if (seen.has(c)) this.errors.push('第' + index + '行：重复编码 ' + c)
              seen.add(c)
            })
            this.rows.push({ product: +product, qty: +qty, price: +price, serial, alt })
          }
        })
      } catch (err) { this.errors.push(err.message || '工作簿解析失败') }
    },
    async commit () {
      const result = this.mode === '商品' ? await this.shop.save('products', this.rows)
        : await this.shop.save('bill', { kind: '期初', key: this.request, lines: this.rows })
      if (result) this.reset()
    },
    async backup () {
      const file = await axios.get('/shop/backup', { responseType: 'blob' })
      if (file.type !== 'application/octet-stream') return this.$message.error('备份不可用')
      const head = new Uint8Array(await file.slice(0, 2).arrayBuffer())
      download(file, head[0] === 31 && head[1] === 139 ? 'shop.sql.gz' : 'shop.sql')
    },
    async password () {
      if (!this.oldPwd || this.newPwd.length < 8 || this.newPwd === this.oldPwd) return this.$message.warning('请填写原密码和至少 8 位不同的新密码')
      const res = await axios.put('/user/updatePwd', { oldpassword: md5(this.oldPwd), password: md5(this.newPwd) })
      if (res.data && res.data.status === 1) this.shop.logout()
      else this.$message.error('修改失败，请核对原密码')
    }
  }
}
</script>
