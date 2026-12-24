import Vue from 'vue'
import router from './router'
import { USER_ID, ACCESS_TOKEN } from '@/store/mutation-types'

router.beforeEach((to, from, next) => {
  if (to.name === 'login' || (Vue.ls.get(USER_ID) && Vue.ls.get(ACCESS_TOKEN))) next()
  else next({ name: 'login' })
})
