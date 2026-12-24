<template>
  <div class="shop">
    <aside>
      <div class="brand"><span>PC</span> 电脑库存管理</div>
      <nav v-for="group in groups" :key="group[0]">
        <small>{{group[0]}}</small>
        <button v-for="name in group.slice(1)" :key="name" :class="{active:page===name}" @click="go(name)">{{name}}
          <em v-if="name==='库存预警' && state && state.data.settings.alert && low.length">{{low.length}}</em>
        </button>
      </nav>
    </aside>
    <main>
      <header><h2>{{page}}</h2><span class="grow"></span><span>{{state && state.data.settings.name}}</span>
        <button @click="refresh" :disabled="busy">刷新</button><button @click="logout">退出登录</button></header>
      <div class="workspace">
        <div v-if="fault" class="error">{{fault}}</div>
        <component v-if="state" :is="view" :key="revision" :page="page" :seed="seed"/>
        <div v-else-if="!fault" class="panel">正在读取门店数据…</div>
      </div>
    </main>
  </div>
</template>
<script>
import { axios } from '@/utils/request'
import { ledger } from './ledger'
import Catalog from './Catalog'
import Trade from './Trade'
import Inventory from './Inventory'
import Records from './Records'
import Report from './Report'
import Tools from './Tools'
import { ACCESS_TOKEN } from '@/store/mutation-types'
import Vue from 'vue'

const groups = [
  ['首页', '经营概览'], ['档案', '商品管理', '供应商', '客户'], ['开单', '采购入库', '销售出库', '退货单'],
  ['库存', '库存查询', '库存预警', '盘点与调整'], ['查询', '单据查询', '销售查询', '财务报表'],
  ['工具', '核价表', '数据导入导出', '系统设置']
]
export default {
  components: { Catalog, Trade, Inventory, Records, Report, Tools },
  provide () { return { shop: this } },
  data: () => ({ groups, state: null, page: '经营概览', seed: {}, revision: 0, busy: false, fault: '' }),
  computed: {
    low () { return this.state.data.products.filter(p => p.enabled && p.qty <= p.low) },
    view () {
      if (this.page === '退货单') return 'Records'
      if (this.page === '财务报表') return 'Report'
      return ['Report', 'Catalog', 'Trade', 'Inventory', 'Records', 'Tools'][groups.findIndex(g => g.slice(1).includes(this.page))]
    }
  },
  created () { this.refresh() },
  methods: {
    go (name, seed = {}) {
      if (this.busy) return
      this.seed = seed
      this.page = name
      this.revision++
    },
    async logout () {
      await this.$store.dispatch('Logout')
      Vue.ls.remove(ACCESS_TOKEN)
      this.$router.replace('/user/login')
    },
    async refresh () {
      try {
        const result = await axios.get('/shop/state')
        if (!result.products) throw new Error(result.error || '门店数据不可用，请重新登录')
        this.state = ledger(result)
        this.fault = ''
      } catch (e) {
        this.fault = e.message + '。请检查服务、登录状态及门店数据库脚本，再点击刷新。'
      }
    },
    async save (path, body) {
      if (this.busy) return
      this.busy = true
      try {
        const result = await axios.post('/shop/' + path, body)
        if (result && result.error) throw new Error(result.error)
        if (!result || result.code) throw new Error((result && result.message) || '提交失败')
        await this.refresh()
        this.$message.success(result.number ? '已保存单据 ' + result.number : '已保存')
        return result
      } catch (e) { this.$message.error(e.message || '操作失败') } finally { this.busy = false }
    }
  }
}
</script>
<style src="./store.css"></style>
