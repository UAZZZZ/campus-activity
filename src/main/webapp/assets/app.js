(function () {
  // 应用部署在 /campus-activity/ 下，按当前页面目录推断上下文路径，
  // 避免以 / 开头的接口地址被解析到站点根目录导致 404。
  const CONTEXT = location.pathname.replace(/[^/]*$/, '');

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
    el._t = setTimeout(() => { el.className = 'toast'; }, 2800);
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
      OFFERED: ['brand', '待确认名额'], CANCELLED: ['', '已取消'],
      SKIPPED: ['bad', '已跳过'], EXPIRED: ['', '已超时']
    };
    const t = map[state] || ['', state];
    return '<span class="tag ' + t[0] + '"><i class="dot"></i>' + t[1] + '</span>';
  }

  function statusTag(status) {
    const map = {
      PUBLISHED: ['ok', '报名中'], PENDING: ['warn', '待审核'],
      ENDED: ['', '已结束'], CANCELLED: ['bad', '已取消'], REJECTED: ['bad', '已驳回']
    };
    const t = map[status] || ['', status];
    return '<span class="tag ' + t[0] + '">' + t[1] + '</span>';
  }

  function openModal(html) {
    let mask = document.getElementById('caModal');
    if (!mask) {
      mask = document.createElement('div');
      mask.id = 'caModal';
      mask.className = 'modal-mask';
      mask.innerHTML = '<div class="modal" id="caModalBody"></div>';
      mask.addEventListener('click', (e) => { if (e.target === mask) closeModal(); });
      document.body.appendChild(mask);
    }
    mask.querySelector('.modal').innerHTML = html;
    mask.classList.add('open');
  }

  function closeModal() {
    const mask = document.getElementById('caModal');
    if (mask) mask.classList.remove('open');
  }

  /* ---------- 站内通知 ---------- */
  async function refreshNotifications() {
    const el = document.getElementById('caBellCount');
    if (!el) return;
    try {
      const d = await get('/api/notifications');
      if (d.unread > 0) {
        el.textContent = d.unread > 99 ? '99+' : d.unread;
        el.classList.remove('hidden');
      } else {
        el.classList.add('hidden');
      }
    } catch (e) { }
  }

  async function openNotifications() {
    try {
      const d = await get('/api/notifications');
      const items = d.items || [];
      const rows = items.length
        ? items.map(n =>
          '<div class="notif-item' + (n.read ? '' : ' unread') + '">' +
            '<div class="notif-title">' + esc(n.title) + '</div>' +
            '<div class="notif-content">' + esc(n.content) + '</div>' +
            '<div class="notif-time">' + esc((n.createdAt || '').slice(0, 19)) + '</div>' +
          '</div>').join('')
        : '<div class="empty"><b>暂无通知</b>审核结果、候补递补、活动取消等都会在这里提醒。</div>';
      openModal(
        '<div class="modal-head"><div><h2>消息通知</h2>' +
        '<p>审核结果、候补递补、活动取消等重要事件</p></div>' +
        '<button class="btn ghost sm" onclick="CA.closeModal()">关闭</button></div>' +
        '<div class="notif-list">' + rows + '</div>' +
        (d.unread > 0
          ? '<div class="mt12"><button class="btn primary sm" onclick="CA.markNotificationsRead()">全部标记已读</button></div>'
          : '')
      );
    } catch (e) { toast(e.message, true); }
  }

  async function markNotificationsRead() {
    try {
      await post('/api/notifications/read', {});
      await refreshNotifications();
      closeModal();
      toast('已全部标记为已读');
    } catch (e) { toast(e.message, true); }
  }

  function guard(role) {
    get('/api/sessions').then(me => {
      if (role && me.role !== role) {
        location.href = me.role.toLowerCase() + '.html';
      } else {
        window.__me = me;
        if (window.__init) window.__init(me);
        refreshNotifications();
      }
    }).catch(() => { location.href = 'index.html'; });
  }

  async function logout() {
    try { await del('/api/sessions'); } catch (e) { }
    location.href = 'index.html';
  }

  const ICONS = {
    calendar: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><rect x="3" y="5" width="18" height="16" rx="3"/><path d="M8 3v4M16 3v4M3 10h18"/></svg>',
    pin: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M12 21s7-5.2 7-11a7 7 0 1 0-14 0c0 5.8 7 11 7 11z"/><circle cx="12" cy="10" r="2.6"/></svg>',
    users: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><circle cx="9" cy="8" r="3.4"/><path d="M2.5 20c.6-3.4 3.3-5.4 6.5-5.4s5.9 2 6.5 5.4M16 5.4a3.2 3.2 0 0 1 0 6M18.4 20h3c-.2-2.6-1.6-4.4-3.7-5.1"/></svg>',
    check: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M20 6 9 17l-5-5"/></svg>',
    clock: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><circle cx="12" cy="12" r="9"/><path d="M12 7v5l3.2 2"/></svg>',
    spark: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3v3.5M12 17.5V21M3 12h3.5M17.5 12H21M5.6 5.6l2.5 2.5M15.9 15.9l2.5 2.5M18.4 5.6l-2.5 2.5M8.1 15.9l-2.5 2.5"/></svg>'
  };

  window.CA = {
    api, get, post, put, del, toast, esc, stateTag, statusTag, guard, logout,
    openModal, closeModal, ICONS,
    refreshNotifications, openNotifications, markNotificationsRead
  };
})();
