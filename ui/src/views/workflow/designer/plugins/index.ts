// @ts-nocheck warm-flow design tool third-party source code: only type check is skipped, runtime logic is unchanged (host type check strategy)
import cache from './cache'
import modal from './modal'

export default function installPlugins(app){
  // 缓存对象
  app.config.globalProperties.$cache = cache
  // 模态框对象
  app.config.globalProperties.$modal = modal
}
