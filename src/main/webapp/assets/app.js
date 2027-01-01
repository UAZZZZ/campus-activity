(function () {
  const TOKEN_COOKIE = 'ca_token';
  // 应用部署在 /campus-activity/ 下，按当前页面目录推断上下文路径，
  // 避免以 / 开头的接口地址被解析到站点根目录导致 404。
  const CONTEXT = location.pathname.replace(/[^/]*$/, '');

  function cookie(name) {
    const m = document.cookie.match(new RegExp('(^| )' + name + '=([^;]+)'));
    return m ? m[2] : '';
  }

  async function api(path, options) {
    const opt = Object.assign({ credentials: 'same-origin', headers: {} }, options || {});
    if (opt.body && typeof opt.body !== 'string') {
      opt.headers['Content-Type'] = 'application/json';
      opt.body = JSON.stringify(opt.body);
    }
    const url = CONTEXT + path.replace(/^\//, '');
    const res = await fetch(url, opt);
    let data;
    const text = await res.text();
    try { data = text ? JSON.parse(text) : null; } catch (e) { data = text; }
    if (!res.ok) {
      const msg = (data && data.message) || '请求失败（' + res.status + '）';
      const err = new Error(msg);
      err.status = res.status;
      throw err;
    }
    return data;
  }

  const get = (p) => api(p);
  const post = (p, body) => api(p, { method: 'POST', body: body || {} });
  const put = (p, body) => api(p, { method: 'PUT', body: body || {} });
  const del = (p) => api(p, { method: 'DELETE' });

  function toast(msg, isErr) {
    let el = document.getElementById('toast');
    if (!el) {
      el = document.createElement('div');
      el.id = 'toast';
      el.className = 'toast';
      document.body.appendChild(el);
    }
    el.textContent = msg;
    el.className = 'toast show' + (isErr ? ' err' : '');
    clearTimeout(el._t);
    el._t = setTimeout(() => { el.className = 'toast'; }, 2600);
  }

  function esc(s) {
    if (s == null) return '';
    return String(s).replace(/[&<>"']/g, c => ({
      '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
    })[c]);
  }

  function stateTag(state) {
    const map = {
      ENROLLED: ['ok', '已报名'], WAITLISTED: ['warn', '候补中'],
      CANCELLED: ['', '已取消'], SKIPPED: ['bad', '已跳过']
    };
    const t = map[state] || ['', state];
    return '<span class="tag ' + t[0] + '">' + t[1] + '</span>';
  }

  function statusTag(status) {
    const map = {
      PUBLISHED: ['ok', '报名中'], PENDING: ['warn', '待审核'],
      ENDED: ['', '已结束'], CANCELLED: ['bad', '已取消']
    };
    const t = map[status] || ['', status];
    return '<span class="tag ' + t[0] + '">' + t[1] + '</span>';
  }

  function guard(role) {
    get('/api/sessions').then(me => {
      if (role && me.role !== role) {
        location.href = me.role.toLowerCase() + '.html';
      } else {
        window.__me = me;
        if (window.__init) window.__init(me);
      }
    }).catch(() => { location.href = 'index.html'; });
  }

  async function logout() {
    try { await del('/api/sessions'); } catch (e) {}
    location.href = 'index.html';
  }

  window.CA = { api, get, post, put, del, toast, esc, stateTag, statusTag, guard, logout, cookie };
})();
