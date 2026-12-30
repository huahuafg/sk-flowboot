import axios from 'axios'
import { getUiAdapter } from '@wf/ui/uiAdapter'
import { tansParams } from '@wf/utils/ruoyi'
import cache from '@wf/plugins/cache'
import { AuthStorage } from "@/utils/auth";

axios.defaults.headers['Content-Type'] = 'application/json;charset=utf-8'
// 创建axios实例
const service = axios.create({
  // axios中请求配置有baseURL选项，表示请求URL公共部分
  // 与宿主统一走 VITE_APP_BASE_API，设计器后端接口路径前缀为 /warm-flow，最终 /api/warm-flow/**
  baseURL: import.meta.env.VITE_APP_BASE_API,
  // 超时
  timeout: 10000
})

// request拦截器
service.interceptors.request.use(config => {
  // 是否需要防止数据重复提交
  const isRepeatSubmit = (config.headers || {}).repeatSubmit === false
  // 共享宿主 token（AuthStorage 统一存储）
  const token = AuthStorage.getAccessToken();
  if (token) {
    config.headers['Authorization'] = 'Bearer ' + token
  }
  // get请求映射params参数
  if (config.method === 'get' && config.params) {
    let url = config.url + '?' + tansParams(config.params);
    url = url.slice(0, -1);
    config.params = {};
    config.url = url;
  }
  if (!isRepeatSubmit && (config.method === 'post' || config.method === 'put')) {
    const requestObj = {
      url: config.url,
      data: typeof config.data === 'object' ? JSON.stringify(config.data) : config.data,
      time: new Date().getTime()
    }
    const requestSize = Object.keys(JSON.stringify(requestObj)).length; // 请求数据大小
    const limitSize = 5 * 1024 * 1024; // 限制存放数据5M
    if (requestSize >= limitSize) {
      return config;
    }
    const sessionObj = cache.session.getJSON('sessionObj')
    if (sessionObj === undefined || sessionObj === null || sessionObj === '') {
      cache.session.setJSON('sessionObj', requestObj)
    } else {
      const s_url = sessionObj.url;                // 请求地址
      const s_data = sessionObj.data;              // 请求数据
      const s_time = sessionObj.time;              // 请求时间
      const interval = 1000;                       // 间隔时间(ms)，小于此时间视为重复提交
      if (s_data === requestObj.data && requestObj.time - s_time < interval && s_url === requestObj.url) {
        const message = '数据正在处理，请勿重复提交';
        console.warn(`[${s_url}]: ` + message)
        return Promise.reject(new Error(message))
      } else {
        cache.session.setJSON('sessionObj', requestObj)
      }
    }
  }
  return config
}, error => {
    Promise.reject(error)
})

// 响应拦截器
service.interceptors.response.use(res => {
    // 未设置状态码则默认成功状态
    const code = res.data.code || 200;
    // 获取错误信息
    const msg = res.data.msg
    // 二进制数据则直接返回
    if (res.request.responseType ===  'blob' || res.request.responseType ===  'arraybuffer') {
      return res.data
    }
     if (code !== 200) {
      getUiAdapter().notify('error', { title: msg })
      return Promise.reject(new Error(msg))
    } else {
      return  Promise.resolve(res.data)
    }
  },
  error => {
    const status = error?.response?.status;
    const serverMsg = error?.response?.data?.msg;
    let message: string = serverMsg || error?.message || "请求失败，请稍后重试";
    if (!serverMsg) {
      if (status === 401) {
        message = "登录已过期，请重新登录";
      } else if (status === 403) {
        message = "权限不足：您没有访问流程设计器的权限，请联系管理员在「角色管理」中分配对应菜单权限";
      } else if (status === 404) {
        message = "请求的接口不存在";
      } else if (status && status >= 500) {
        message = "服务器内部异常，请稍后重试";
      } else if (message === "Network Error") {
        message = "后端接口连接异常，请检查网络或服务状态";
      } else if (message.includes("timeout")) {
        message = "请求超时，请稍后重试";
      }
    }
    const now = Date.now();
    const win = window as any;
    if (win.__wfLastErrMsg !== message || now - (win.__wfLastErrAt || 0) >= 1500) {
      win.__wfLastErrMsg = message;
      win.__wfLastErrAt = now;
      getUiAdapter().message('error', { message, duration: 4 * 1000 });
    }
    const handledErr = new Error(message) as Error & { _handled?: boolean };
    handledErr._handled = true;
    return Promise.reject(handledErr);
  }
)

export default service
