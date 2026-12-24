<template>
  <div>
    <div v-if="!inline" class="panel">
      <div class="bar">
        <input v-model="q" class="grow" :placeholder="product?'名称、品牌、型号、配置':'名称、联系人、电话'">
        <template v-if="product">
          <select v-model="category"><option value="">全部分类</option><option v-for="c in categories" :key="c">{{c}}</option></select>
          <label><input type="checkbox" v-model="inStock"> 只看有货</label>
        </template>
        <button class="primary" @click="edit()">＋ 新增{{product?'商品':page}}</button>
      </div>
      <div class="scroll"><table>
        <thead><tr><th v-for="h in headers" :key="h">{{h}}</th><th>状态</th><th>操作</th></tr></thead>
        <tbody><tr v-for="r in filtered" :key="r.id">
          <template v-if="product"><td>{{caption(r)}}</td><td>{{r.category}}</td><td>{{r.serial?'整机':'配件'}}</td><td>{{r.qty}} {{r.unit}}</td><td>{{r.sold}}</td><td>{{yuan(r.buy)}}</td><td>{{yuan(r.price)}}</td><td>{{r.low}}</td></template>
          <template v-else><td>{{r.name}}</td><td>{{r.person}}</td><td>{{r.phone}}</td><td>{{r.wechat}}</td><td>{{r.address}}</td><td>{{r.note}}</td></template>
          <td>{{r.enabled?'启用':'停用'}}</td><td><button v-if="!r.fixed" @click="edit(r)">编辑</button><span v-else>系统默认</span></td>
        </tr></tbody>
      </table></div>
      <div class="hint">共 {{filtered.length}} 条{{ product && inStock ? '，取消“只看有货”可查看尚未入库的商品' : '' }}</div>
    </div>
    <button v-else type="button" @click="edit()">＋ {{product?'商品':page}}</button>
    <a-modal v-if="form" visible :title="(form.id?'修改':'新增') + (product?'商品':page)" :confirmLoading="shop.busy" @ok="save" @cancel="form=null" okText="保存">
      <form class="shop-form" @submit.prevent="save">
        <label v-for="(title,field) in fields" :key="field">{{title}}
          <input v-model.trim="form[field]" :required="field==='name'" :maxlength="field==='spec'||field==='note'?500:100">
        </label>
        <template v-if="product">
          <label>参考进价<input v-model.number="form.buy" type="number" min="0" step="0.01"></label>
          <label>参考售价<input v-model.number="form.price" type="number" min="0" step="0.01"></label>
          <label>预警线<input v-model.number="form.low" type="number" min="0" step="1"></label>
          <label><input type="checkbox" :disabled="!!form.id" v-model="form.serial"> 整机，逐台扫码</label>
        </template>
        <label><input type="checkbox" v-model="form.enabled"> 启用</label>
        <button hidden>保存</button>
      </form>
    </a-modal>
  </div>
</template>
<script>
import common from './ledger'
export default {
  mixins: [common],
  props: { page: String, inline: Boolean },
  data: () => ({ form: null, q: '', category: '', inStock: true }),
  computed: {
    product () { return this.page === '商品管理' },
    fields () {
      return this.product ? { name: '商品名称 *', brand: '品牌', model: '型号', spec: '配置', category: '分类', unit: '单位' }
        : { name: '名称 *', person: '联系人', phone: '电话', wechat: '微信', address: '地址', note: '备注' }
    },
    headers () { return this.product ? ['商品与配置', '分类', '管理方式', '在库', '净售', '参考进价', '参考售价', '预警线'] : Object.values(this.fields) },
    categories () { return [...new Set(this.data.products.map(p => p.category).filter(Boolean))] },
    filtered () {
      return this.product ? this.data.products.filter(p => (!this.inStock || p.qty > 0) && (!this.category || p.category === this.category) && this.match(this.q, this.caption(p)))
        : this.data.contacts.filter(c => c.type === this.page && this.match(this.q, c.name, c.person, c.phone))
    }
  },
  methods: {
    edit (r) {
      const base = this.product ? { serial: true, unit: '台', low: 3, buy: 0, price: 0 } : { type: this.page }
      const form = { id: 0, enabled: true, ...base }
      Object.keys(this.fields).forEach(k => { if (!(k in form)) form[k] = '' })
      if (r) Object.keys(form).forEach(k => { form[k] = r[k] })
      this.form = form
    },
    async save () {
      if (!this.form.name || (this.product && (!Number.isInteger(this.form.low) || this.form.low < 0))) return this.$message.warning('请检查名称和预警线')
      const result = await this.shop.save(this.product ? 'products' : 'contact', this.product ? [this.form] : this.form)
      if (result) {
        this.form = null
        this.$emit('saved', this.product ? result[0] : result)
      }
    }
  }
}
</script>
