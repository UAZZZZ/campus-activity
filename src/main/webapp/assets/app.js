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

  /* ---------- 图标 ---------- */
  const ICONS = {
    calendar: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><rect x="3" y="5" width="18" height="16" rx="3"/><path d="M8 3v4M16 3v4M3 10h18"/></svg>',
    pin: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M12 21s7-5.2 7-11a7 7 0 1 0-14 0c0 5.8 7 11 7 11z"/><circle cx="12" cy="10" r="2.6"/></svg>',
    users: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><circle cx="9" cy="8" r="3.4"/><path d="M2.5 20c.6-3.4 3.3-5.4 6.5-5.4s5.9 2 6.5 5.4M16 5.4a3.2 3.2 0 0 1 0 6M18.4 20h3c-.2-2.6-1.6-4.4-3.7-5.1"/></svg>',
    check: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M20 6 9 17l-5-5"/></svg>',
    clock: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><circle cx="12" cy="12" r="9"/><path d="M12 7v5l3.2 2"/></svg>',
    spark: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3v3.5M12 17.5V21M3 12h3.5M17.5 12H21M5.6 5.6l2.5 2.5M15.9 15.9l2.5 2.5M18.4 5.6l-2.5 2.5M8.1 15.9l-2.5 2.5"/></svg>',
    bell: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M18 8a6 6 0 0 0-12 0c0 7-3 8-3 8h18s-3-1-3-8"/><path d="M13.7 21a2 2 0 0 1-3.4 0"/></svg>',
    megaphone: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M4 10v4a1 1 0 0 0 1 1h2l7 4V5L7 9H5a1 1 0 0 0-1 1z"/><path d="M17.5 9.5a3.5 3.5 0 0 1 0 5M20 7a7 7 0 0 1 0 10"/></svg>',
    warn: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M12 4 3 20h18L12 4z"/><path d="M12 10v4.5M12 17.2v.3"/></svg>',
    close: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M6 6l12 12M18 6 6 18"/></svg>',
    info: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><circle cx="12" cy="12" r="9"/><path d="M12 11v5M12 7.8v.3"/></svg>',
    doc: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M6 3h8l4 4v14H6z"/><path d="M14 3v4h4M9 12h6M9 16h4"/></svg>'
  };

  /* ---------- 弹窗（统一外壳：图标 + 标题 + 内容 + 底栏） ---------- */
  function modalShell(opts) {
    const o = opts || {};
    const icon = o.icon
      ? '<span class="m-ico' + (o.tone ? ' ' + o.tone : '') + '">' + o.icon + '</span>'
      : '';
    return '<div class="modal-head">' +
        '<div class="modal-head-l">' + icon +
          '<div class="modal-head-t">' +
            '<h2>' + (o.title || '') + '</h2>' +
            (o.subtitle ? '<p>' + o.subtitle + '</p>' : '') +
          '</div>' +
        '</div>' +
        '<button class="modal-x" type="button" aria-label="关闭" onclick="CA.closeModal()">' + ICONS.close + '</button>' +
      '</div>' +
      '<div class="modal-body">' + (o.body || '') + '</div>' +
      (o.footer ? '<div class="modal-foot">' + o.footer + '</div>' : '');
  }

  function openModal(html, size) {
    let mask = document.getElementById('caModal');
    if (!mask) {
      mask = document.createElement('div');
      mask.id = 'caModal';
      mask.className = 'modal-mask';
      mask.innerHTML = '<div class="modal" id="caModalBody" role="dialog" aria-modal="true"></div>';
      mask.addEventListener('click', (e) => { if (e.target === mask) closeModal(); });
      document.body.appendChild(mask);
    }
    const box = mask.querySelector('.modal');
    box.className = 'modal' + (size ? ' ' + size : '');
    box.innerHTML = html;
    mask.classList.add('open');
    document.body.classList.add('modal-open');
    setTimeout(() => {
      const el = box.querySelector('input:not([type=hidden]), textarea');
      if (el) el.focus();
    }, 60);
  }

  function closeModal() {
    const mask = document.getElementById('caModal');
    if (mask) mask.classList.remove('open');
    document.body.classList.remove('modal-open');
  }

  document.addEventListener('keydown', function (e) {
    if (e.key === 'Escape') closeModal();
  });

  /** 统一风格的确认框，替代浏览器原生 confirm */
  function confirmDialog(opts) {
    const o = opts || {};
    return new Promise((resolve) => {
      openModal(modalShell({
        title: esc(o.title || '请确认操作'),
        icon: ICONS.warn,
        tone: o.danger ? 'danger' : '',
        body: '<div class="confirm-text">' + (o.message || '') + '</div>',
        footer: '<button class="btn ghost" type="button" id="caConfirmNo">' + esc(o.cancelText || '取消') + '</button>' +
          '<button class="btn ' + (o.danger ? 'danger-solid' : 'primary') + '" type="button" id="caConfirmYes">' +
          esc(o.okText || '确定') + '</button>'
      }), 'modal-sm');
      const yes = document.getElementById('caConfirmYes');
      const no = document.getElementById('caConfirmNo');
      if (yes) yes.onclick = () => { closeModal(); resolve(true); };
      if (no) no.onclick = () => { closeModal(); resolve(false); };
    });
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

  function notifKind(n) {
    const t = n.title || '';
    if (t.indexOf('公告') === 0) return '<span class="notif-kind brand">公告</span>';
    if (t.indexOf('取消') >= 0 || t.indexOf('驳回') >= 0 || t.indexOf('跳过') >= 0 || t.indexOf('超时') >= 0) {
      return '<span class="notif-kind warn">提醒</span>';
    }
    if (t.indexOf('通过') >= 0 || t.indexOf('确认') >= 0) return '<span class="notif-kind ok">进展</span>';
    return '<span class="notif-kind">消息</span>';
  }

  async function openNotifications() {
    try {
      const d = await get('/api/notifications');
      const items = d.items || [];
      const rows = items.length
        ? items.map(n =>
          '<div class="notif-item' + (n.read ? '' : ' unread') + '">' +
            '<div class="notif-title">' + notifKind(n) + esc(n.title) + '</div>' +
            '<div class="notif-content">' + esc(n.content) + '</div>' +
            '<div class="notif-time">' + esc((n.createdAt || '').slice(0, 19)) + '</div>' +
          '</div>').join('')
        : '<div class="empty"><b>暂无通知</b>审核结果、候补递补、活动取消与校园公告都会在这里提醒。</div>';
      openModal(modalShell({
        title: '消息通知',
        subtitle: d.unread > 0 ? '你有 ' + d.unread + ' 条未读消息' : '全部消息已读',
        icon: ICONS.bell,
        body: '<div class="notif-list">' + rows + '</div>',
        footer: (d.unread > 0
          ? '<button class="btn primary sm" type="button" onclick="CA.markNotificationsRead()">全部标记已读</button>'
          : '') + '<button class="btn sm" type="button" onclick="CA.closeModal()">关闭</button>'
      }));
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

  /* ---------- 校园公告（按校区展示，点击查看详情） ---------- */
  function noticeModal(n) {
    openModal(modalShell({
      title: esc(n.title),
      subtitle: (n.campus ? esc(n.campus) : '全校') + ' · ' +
        esc(n.authorName || '校区管理员') + ' · ' + esc((n.createdAt || '').slice(0, 16)),
      icon: ICONS.megaphone,
      body: '<div class="notice-content">' + esc(n.content) + '</div>',
      footer: '<button class="btn sm" type="button" onclick="CA.closeModal()">关闭</button>'
    }));
  }

  function openNotice(id) {
    const n = (window.__notices || []).find(x => x.id === id);
    if (n) noticeModal(n);
  }

  function openNotices() {
    const list = window.__notices || [];
    const rows = list.map(n =>
      '<button class="notice-row" type="button" onclick="CA.openNotice(' + n.id + ')">' +
        '<span class="notice-tag">' + (n.campus ? esc(n.campus) : '全校') + '</span>' +
        '<span class="notice-title">' + esc(n.title) + '</span>' +
        '<span class="notice-date">' + esc((n.createdAt || '').slice(5, 10)) + '</span>' +
      '</button>').join('');
    openModal(modalShell({
      title: '校园公告',
      subtitle: '共 ' + list.length + ' 条 · 按所属校区展示全校公告与本校区公告',
      icon: ICONS.megaphone,
      body: '<div class="notice-list modal-notice-list">' + rows + '</div>',
      footer: '<button class="btn sm" type="button" onclick="CA.closeModal()">关闭</button>'
    }));
  }

  async function loadAnnouncements() {
    const box = document.getElementById('noticeBar');
    if (!box) return;
    try {
      const list = await get('/api/announcements');
      window.__notices = list || [];
      if (!list || !list.length) {
        box.classList.add('hidden');
        return;
      }
      box.classList.remove('hidden');
      const items = list.slice(0, 2).map(n =>
        '<button class="notice-row" type="button" onclick="CA.openNotice(' + n.id + ')">' +
          '<span class="notice-tag">' + (n.campus ? esc(n.campus) : '全校') + '</span>' +
          '<span class="notice-title">' + esc(n.title) + '</span>' +
          '<span class="notice-date">' + esc((n.createdAt || '').slice(5, 10)) + '</span>' +
        '</button>').join('');
      box.innerHTML = '<div class="notice-head">' +
          '<span class="notice-ico">' + ICONS.megaphone + '</span>' +
          '<b>校园公告</b>' +
          (list.length > 2
            ? '<button class="btn ghost sm" type="button" onclick="CA.openNotices()">查看全部 ' + list.length + ' 条</button>'
            : '') +
        '</div>' +
        '<div class="notice-list">' + items + '</div>';
    } catch (e) { /* 公告加载失败不影响主流程 */ }
  }

  /* ---------- 活动详情弹窗（三角色共用，按角色展示不同信息） ---------- */
  function detailItem(label, value) {
    return '<div class="detail-item"><span>' + label + '</span><b>' + value + '</b></div>';
  }

  function detailStudentActions(a) {
    if (a.status === 'ENDED') return '';
    let act;
    if (!a.myState || a.myState === 'SKIPPED' || a.myState === 'EXPIRED' || a.myState === 'CANCELLED') {
      if (!a.eligible) {
        act = '<button class="btn sm" disabled title="' + esc(a.ineligibleReason) + '">暂不符合报名条件</button>';
      } else if (a.full) {
        act = '<button class="btn light sm" type="button" onclick="CA.closeModal();apply(\'' + a.id + '\')">' +
          (a.myState ? '重新候补' : '加入候补') + '</button>';
      } else {
        act = '<button class="btn primary sm" type="button" onclick="CA.closeModal();apply(\'' + a.id + '\')">' +
          (a.myState ? '重新报名' : '立即报名') + '</button>';
      }
    } else if (a.myState === 'OFFERED') {
      act = '<button class="btn primary sm" type="button" onclick="CA.closeModal();confirmOffer(\'' + a.id + '\')">确认名额</button>' +
        '<button class="btn sm" type="button" onclick="CA.closeModal();cancel(\'' + a.id + '\')">放弃</button>';
    } else if (a.myState === 'ENROLLED') {
      act = '<button class="btn danger sm" type="button" onclick="CA.closeModal();cancel(\'' + a.id + '\')">取消报名</button>';
    } else {
      act = '<button class="btn sm" type="button" onclick="CA.closeModal();cancel(\'' + a.id + '\')">退出候补</button>';
    }
    return act;
  }

  async function openActivityDetail(id) {
    try {
      const d = await get('/api/activity?id=' + encodeURIComponent(id));
      const role = (window.__me && window.__me.role) || '';
      const pct = Math.max(0, Math.min(100, d.totalScore || 0));
      const usage = d.capacity > 0 ? Math.min(100, Math.round(d.enrolled / d.capacity * 100)) : 0;

      let tags = statusTag(d.status) +
        '<span class="tag brand">' + esc(d.category) + '</span>' +
        '<span class="tag">' + esc(d.campus) + '</span>';
      if (d.hot >= 80) tags += '<span class="tag hot">🔥 热门</span>';
      if (role === 'STUDENT' && d.myState) tags += stateTag(d.myState);
      if (role === 'STUDENT' && d.myState === 'ENROLLED' && d.myAttended) tags += '<span class="tag ok">已签到</span>';

      let body = '<div class="detail-top"><div class="detail-tags">' + tags + '</div>' +
        (role === 'STUDENT'
          ? '<div class="ring" style="--p:' + pct + ';--c:' + (pct >= 80 ? '#4f46e5' : pct >= 50 ? '#0ea5e9' : '#98a2b3') + '" title="匹配度">' +
            '<i><span><b>' + pct + '</b><small>分</small></span></i></div>'
          : '') + '</div>';

      body += '<div class="detail-grid">' +
        detailItem('活动时间', esc(d.startTime) + ' ~ ' + esc((d.endTime || '').slice(11, 16))) +
        detailItem('报名截止', esc(d.regDeadline)) +
        detailItem('活动地点', d.location ? esc(d.location) : '待定') +
        detailItem('主办方', esc(d.organizerName || d.organizerId) + '（' + esc(d.organizerId) + '）') +
        detailItem('报名条件', d.eligibility ? esc(d.eligibility) : '不限') +
        detailItem('名额情况', '已报名 <b>' + d.enrolled + '</b> / ' + d.capacity + ' · 候补 ' + d.waiting +
          (d.full ? ' <span class="tag warn">已满</span>' : ' <span class="tag ok">有名额</span>')) +
      '</div>' +
      '<div class="meter' + (d.full ? ' full' : '') + '"><span style="width:' + usage + '%"></span></div>';

      if (d.description) {
        body += '<div class="detail-section"><h4>活动介绍</h4><p>' + esc(d.description) + '</p></div>';
      }

      if (role === 'STUDENT') {
        if (!d.eligible) {
          body += '<div class="cond-bad" style="margin-top:14px">⚠ ' + esc(d.ineligibleReason) + '</div>';
        } else if (d.eligibility) {
          body += '<div class="cond-ok" style="margin-top:14px">✓ 你符合本活动的报名条件：' + esc(d.eligibility) + '</div>';
        }
        body += '<div class="detail-section"><h4>推荐匹配</h4>' +
          '<div class="dims">' +
            '<span class="dim' + (d.interestScore > 0 ? ' on' : '') + '">兴趣 +' + d.interestScore + '</span>' +
            '<span class="dim' + (d.campusScore > 0 ? ' on' : '') + '">校区 +' + d.campusScore + '</span>' +
            '<span class="dim' + (d.timeScore > 0 ? ' on' : '') + '">时间 +' + d.timeScore + '</span>' +
          '</div>' +
          '<div class="reason" style="margin-top:8px">' + esc(d.reason) + '</div></div>';

        if (d.myState === 'OFFERED') {
          body += '<div class="offer-box" style="margin-top:14px">🎯 你已获得候补递补名额，请在 <b>' +
            esc((d.myOfferDeadline || '').slice(5, 16)) + '</b> 前确认，逾期名额将顺延给下一位。</div>';
        } else if (d.myState === 'WAITLISTED') {
          body += '<div class="offer-box" style="margin-top:14px">⏳ 你当前在候补队列第 <b>' + d.myQueueNo +
            '</b> 位，有名额释放时会按顺序复核并发放待确认名额。</div>';
        } else if (d.myState === 'SKIPPED' || d.myState === 'EXPIRED') {
          body += '<div class="cond-bad" style="margin-top:14px">' +
            (d.myState === 'SKIPPED' ? '递补时已跳过：' : '名额确认超时：') +
            esc(d.mySkipReason || '—') + '</div>';
        }
      } else if (role === 'ORGANIZER' || role === 'ADMIN') {
        const s = d.rosterStats || {};
        body += '<div class="detail-section"><h4>报名与签到</h4><div class="stat-chips">' +
          '<span class="chip-stat">已报名 <b>' + (s.enrolled || 0) + '</b></span>' +
          '<span class="chip-stat">待确认 <b>' + (s.offered || 0) + '</b></span>' +
          '<span class="chip-stat">候补 <b>' + (s.waitlisted || 0) + '</b></span>' +
          '<span class="chip-stat">跳过 <b>' + (s.skipped || 0) + '</b></span>' +
          '<span class="chip-stat">超时 <b>' + (s.expired || 0) + '</b></span>' +
          '<span class="chip-stat">已取消 <b>' + (s.cancelled || 0) + '</b></span>' +
          '<span class="chip-stat ok">已签到 <b>' + (s.attended || 0) + '</b></span>' +
        '</div>';
        if (d.checkinCode) {
          body += '<div class="detail-checkin">现场签到码 <span class="checkin-code">' + esc(d.checkinCode) + '</span> ' +
            (d.checkinOpen ? '<span class="tag ok">签到已开启</span>' : '<span class="tag">签到未开启</span>') + '</div>';
        }
        body += '</div>';
        if (d.reviewRemark && d.reviewRemark !== '审核通过') {
          body += '<div class="detail-section"><h4>审核意见</h4><p>' + esc(d.reviewRemark) + '</p></div>';
        }
      }

      let footer = '';
      if (role === 'STUDENT') {
        footer = detailStudentActions(d);
        if (!footer && d.status === 'ENDED') footer = '<span class="muted small">活动已结束</span>';
      } else if (role === 'ORGANIZER' && typeof window.showRoster === 'function') {
        footer = '<button class="btn primary sm" type="button" onclick="CA.closeModal();showRoster(\'' + d.id + '\')">查看报名名单</button>';
      }
      footer += '<button class="btn sm" type="button" onclick="CA.closeModal()">关闭</button>';

      openModal(modalShell({
        title: esc(d.title),
        subtitle: esc(d.category) + ' · ' + esc(d.campus) + ' · 主办方 ' + esc(d.organizerName || d.organizerId),
        icon: ICONS.calendar,
        body: body,
        footer: footer
      }), 'modal-lg');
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
        loadAnnouncements();
      }
    }).catch(() => { location.href = 'index.html'; });
  }

  async function logout() {
    try { await del('/api/sessions'); } catch (e) { }
    location.href = 'index.html';
  }

  window.CA = {
    api, get, post, put, del, toast, esc, stateTag, statusTag, guard, logout,
    openModal, closeModal, modalShell, confirm: confirmDialog, ICONS,
    refreshNotifications, openNotifications, markNotificationsRead,
    loadAnnouncements, openNotice, openNotices,
    openActivityDetail
  };
})();
