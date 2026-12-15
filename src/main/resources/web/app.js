const $ = (selector) => document.querySelector(selector);
const byId = (id) => document.getElementById(id);
const money = (amount) => 'NT$ ' + amount.toLocaleString('zh-TW');
const clean = (value) => String(value).replace(/[&<>"']/g, (char) => ({
  '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
}[char]));
const time = (value) => value.slice(11, 16);
const dateText = (value) => value.slice(0, 10) + ' ' + time(value);
const available = (show) => show.open && show.remaining > 0;
const statusText = (status) => status === 'CONFIRMED' ? '已確認' : '已取消';
const artwork = {
  M1: { image: 'coast', english: 'NORTH OF THE COAST', genre: '劇情懸疑' },
  M2: { image: 'time', english: 'BEYOND TIME', genre: '科幻懸疑' },
  M3: { image: 'summer', english: 'LETTERS OF SUMMER', genre: '青春愛情' },
  M4: { image: 'fog', english: 'INTO THE MIST', genre: '山林懸疑' },
  M5: { image: 'train', english: 'THE WINTER LINE', genre: '旅途愛情' },
  M6: { image: 'rain', english: 'RAIN AFTER DARK', genre: '都會犯罪' },
  M7: { image: 'stars', english: 'ACROSS THE STARS', genre: '科幻冒險' },
  M8: { image: 'books', english: 'PAGE SEVEN', genre: '文學推理' },
  M9: { image: 'tide', english: 'BETWEEN TIDES', genre: '家庭劇情' }
};

let catalog;
let page;
let day;
let showList = [];
let showRun = 0;
let scheduleRows = [];
let editingId;
let pane = 'schedule';
let orderResult;
let booking;
const paneIds = { schedule: 'schedule-pane', orders: 'manager-orders-pane', sales: 'sales-pane' };
const dialog = byId('booking-dialog');
const bookingBody = byId('booking-body');
const editor = byId('schedule-editor');
const lookupForm = byId('lookup-form');

async function api(path, options = {}) {
  const { method = 'GET', body, params } = options;
  const query = params ? '?' + new URLSearchParams(params) : '';
  const headers = body === undefined ? {} : { 'Content-Type': 'application/json' };
  const response = await fetch('/api/' + path + query, { method, headers, body: JSON.stringify(body) });
  if (response.status === 204) return null;
  const data = await response.json();
  if (!response.ok) throw new Error(data.message || '無法完成操作，請稍後再試。');
  return data;
}

function feedback(id, message = '', isError = true) {
  const element = byId(id);
  element.textContent = message;
  element.classList.toggle('error', isError);
}

function addDays(value, days) {
  const utc = new Date(value + 'T00:00:00Z');
  utc.setUTCDate(utc.getUTCDate() + days);
  return utc.toISOString().slice(0, 10);
}

function getMovie(id) {
  return catalog.movies.find((movie) => movie.id === id);
}

function getRoom(id) {
  return catalog.rooms.find((room) => room.id === id);
}

function openPage() {
  const hash = window.location.hash.slice(1);
  const next = ['orders', 'manage'].includes(hash) ? hash : 'movies';
  const changed = page !== next;
  page = next;
  for (const name of ['movies', 'orders', 'manage']) {
    byId(name + '-page').hidden = name !== page;
  }
  for (const link of document.querySelectorAll('[data-page]')) {
    if (link.dataset.page === page) link.setAttribute('aria-current', 'page');
    else link.removeAttribute('aria-current');
  }
  if (hash === 'showings') byId('showings-title').focus();
  if (changed && hash !== 'showings' && hash !== 'main') {
    window.scrollTo(0, 0);
    if (page !== 'movies') byId(page + '-title').focus();
  }
  if (changed && catalog && page === 'manage') refreshPane();
}

function renderDates() {
  const initial = catalog.today;
  const offset = Math.floor((Date.parse(day) - Date.parse(initial)) / 86400000);
  const stripStart = addDays(initial, 7 * Math.floor(offset / 7));
  const labels = new Intl.DateTimeFormat('zh-TW', { weekday: 'short', timeZone: 'UTC' });
  const strip = byId('date-strip');
  const focused = strip.contains(document.activeElement);
  strip.innerHTML = Array.from({ length: 7 }, (_, index) => {
    const date = addDays(stripStart, index);
    const label = date === initial ? '今天' : date === addDays(initial, 1) ? '明天'
      : labels.format(new Date(date + 'T00:00:00Z'));
    const display = date.slice(5).replace('-', '/');
    return `<button class="date-button" type="button" data-date="${date}" aria-label="${date} ${label}" aria-pressed="${date === day}">
      <span>${label}</span><strong>${display}</strong></button>`;
  }).join('');
  byId('browse-date').value = day;
  const active = strip.querySelector('[aria-pressed="true"]');
  if (focused) active.focus({ preventScroll: true });
  const left = active.offsetLeft - strip.offsetLeft;
  if (left < strip.scrollLeft || left + active.offsetWidth > strip.scrollLeft + strip.clientWidth) {
    strip.scrollLeft = left;
  }
}

async function refreshShows(date, initialList) {
  day = date;
  renderDates();
  const run = ++showRun;
  const grid = byId('movie-grid');
  if (!initialList && grid.children.length === 0) {
    grid.innerHTML = '<p class="empty-state">正在載入放映場次…</p>';
  }
  grid.setAttribute('aria-busy', 'true');
  try {
    const shows = initialList ?? await api('showtimes', { params: { date } });
    if (run !== showRun) return;
    showList = shows;
    renderMovies();
  } catch (error) {
    if (run !== showRun) return;
    showList = [];
    byId('showing-count').textContent = '';
    grid.innerHTML = `<p class="empty-state">${clean(error.message)}
      <button class="button secondary" type="button" id="retry-shows">重試</button></p>`;
  } finally {
    if (run === showRun) grid.setAttribute('aria-busy', 'false');
  }
}

function renderMovies() {
  const onlyOpen = byId('bookable-only').checked;
  const movieId = byId('movie-filter').value;
  const shown = showList.filter((show) => (!onlyOpen || available(show)) && (!movieId || show.movieId === movieId));
  const groups = catalog.movies.map((movie) => ({
    movie, shows: shown.filter((show) => show.movieId === movie.id)
  })).filter((group) => group.shows.length);
  byId('showing-count').textContent = `${groups.length} 部電影 · ${shown.length} 個場次`;
  byId('movie-grid').innerHTML = groups.length ? groups.map(renderMovie).join('')
    : '<p class="empty-state">這天沒有符合條件的場次，請試試其他放映日期。</p>';
}

function renderMovie({ movie, shows }) {
  const art = artwork[movie.id];
  const movieTitle = clean(movie.title);
  return `<article class="movie-card">
    <div class="movie-art"><img src="/images/${art.image}.webp" alt="">
      <span class="art-label" lang="en">${art.english}</span></div>
    <div class="movie-info"><h3>${movieTitle}</h3><p class="movie-meta">${art.genre} · ${movie.minutes} 分鐘</p>
      <div class="showtime-actions">${shows.map((show) => {
        const title = show.open ? (show.remaining > 0 ? '剩 ' + show.remaining + ' 席' : '已售完') : '已開演';
        const room = clean(getRoom(show.roomId).name);
        return `<button class="showtime-button" type="button" data-book="${clean(show.id)}"
            ${available(show) ? '' : 'disabled'} aria-label="${movieTitle} ${time(show.start)} ${room}，${title}">
          <strong>${time(show.start)}</strong><span>${room} · ${title}</span></button>`;
      }).join('')}</div>
    </div></article>`;
}

async function openBooking(id) {
  const context = { id, picks: new Map(), detail: null, busy: false, count: 2 };
  booking = context;
  byId('booking-step').textContent = '線上訂票';
  byId('booking-title').textContent = '選擇座位';
  byId('booking-show').textContent = '';
  bookingBody.innerHTML = '<p class="empty-state" role="status">正在載入座位…</p>';
  if (!dialog.open) dialog.showModal();
  byId('booking-title').focus();
  try {
    context.detail = await api('showtimes/' + id);
    if (booking === context) renderSeatLayout(context);
  } catch (error) {
    if (booking === context) bookingBody.innerHTML = `<p class="empty-state" role="alert">${clean(error.message)}</p>`;
  }
}

function renderSeatLayout(context) {
  const { showtime: show, sold, seats } = context.detail;
  const room = getRoom(show.roomId);
  byId('booking-show').textContent = `${getMovie(show.movieId).title} · ${dateText(show.start)} · ${room.name}`;
  if (!available(show)) {
    bookingBody.innerHTML = '<p class="empty-state" role="status">此場次目前已停止訂票，請選擇其他場次。</p>';
    return;
  }
  const countOptions = Array.from({ length: Math.min(catalog.maxSeats, show.remaining) }, (_, i) => i + 1);
  context.count = Math.min(context.count, countOptions.length);
  bookingBody.innerHTML = `<div class="seat-layout">
    <section aria-label="座位圖">
      <div class="screen">銀幕</div>
      <div class="seat-map ${room.columns === 10 ? 'ten-columns' : ''}">${seats.map((seat) => {
        const taken = sold.includes(seat);
        return `<button class="seat" type="button" data-seat="${clean(seat)}" aria-label="${clean(seat)}${taken ? '，已售出' : ''}"
          aria-pressed="${context.picks.has(seat)}" ${taken ? 'disabled' : ''}>${clean(seat)}</button>`;
      }).join('')}</div>
      <div class="legend"><span><i></i>可選</span><span><i class="picked-key"></i>已選</span><span><i class="sold-key"></i>已售</span></div>
      <div class="recommendation"><label for="seat-count">張數 <select id="seat-count">
        ${countOptions.map((count) => `<option ${count === context.count ? 'selected' : ''}>${count}</option>`).join('')}
      </select></label><button class="button secondary" type="button" id="recommend-seats">推薦連座</button></div>
    </section>
    <section class="ticket-summary" aria-labelledby="summary-title">
      <h3 id="summary-title">座位與票種</h3>
      <ul id="ticket-list" class="ticket-list"></ul>
      <div class="summary-total"><span id="ticket-count">總金額</span><strong id="ticket-total" aria-live="polite"></strong></div>
      <button class="button primary booking-confirm" type="button" id="confirm-booking">確認訂票</button>
    </section>
  </div><p class="feedback error" id="booking-feedback" role="alert"></p>`;
  renderTicketChoices(context);
}

function renderTicketChoices(context) {
  const { prices, seats } = context.detail;
  const ordered = seats.filter((seat) => context.picks.has(seat));
  byId('ticket-list').innerHTML = ordered.length ? ordered.map((seat) => {
    const type = context.picks.get(seat);
    return `<li><span class="ticket-seat">${clean(seat)}</span>
      <select data-ticket="${clean(seat)}" aria-label="${clean(seat)} 票種">
        <option value="ADULT" ${type === 'ADULT' ? 'selected' : ''}>全票 · ${money(prices.ADULT)}</option>
        <option value="STUDENT" ${type === 'STUDENT' ? 'selected' : ''}>學生票 · ${money(prices.STUDENT)}</option>
      </select></li>`;
  }).join('') : `<li><p>請從座位圖選取 1–${catalog.maxSeats} 席。</p></li>`;
  updateTotals(context);
}

function updateTotals(context) {
  const prices = context.detail.prices;
  const amount = [...context.picks.values()].reduce((total, type) => total + prices[type], 0);
  byId('ticket-count').textContent = context.picks.size ? `總金額 · ${context.picks.size} 張` : '總金額';
  byId('ticket-total').textContent = money(amount);
  byId('confirm-booking').disabled = context.busy || context.picks.size === 0;
}

function changeSeat(context, button) {
  const { seat } = button.dataset;
  if (context.picks.has(seat)) {
    context.picks.delete(seat);
  } else if (context.picks.size < catalog.maxSeats) {
    context.picks.set(seat, 'ADULT');
  } else {
    feedback('booking-feedback', `每筆訂單最多可選 ${catalog.maxSeats} 席。`);
    return;
  }
  feedback('booking-feedback');
  button.setAttribute('aria-pressed', context.picks.has(seat));
  renderTicketChoices(context);
}

function setBookingBusy(context, busy) {
  context.busy = busy;
  byId('close-booking').disabled = busy;
  byId('recommend-seats').disabled = busy;
  updateTotals(context);
}

async function recommendSeats(context) {
  context.count = Number(byId('seat-count').value);
  feedback('booking-feedback');
  setBookingBusy(context, true);
  try {
    const seats = await api('showtimes/' + context.id + '/recommendation', { params: { count: context.count } });
    const detail = await api('showtimes/' + context.id);
    if (booking !== context) return;
    const old = context.picks;
    context.detail = detail;
    context.picks = new Map(seats.filter((seat) => detail.seats.includes(seat) && !detail.sold.includes(seat))
      .map((seat) => [seat, old.get(seat) ?? 'ADULT']));
    context.busy = false;
    renderSeatLayout(context);
    const recommend = byId('recommend-seats');
    if (recommend) {
      recommend.focus();
      const complete = context.picks.size === context.count;
      feedback('booking-feedback', complete ? '已選取推薦座位。' : '座位已更新，請確認選位。', !complete);
    }
  } catch (error) {
    if (booking === context) feedback('booking-feedback', error.message);
  } finally {
    if (booking === context) finishBookingRequest(context);
  }
}

function finishBookingRequest(context) {
  byId('close-booking').disabled = false;
  if (byId('confirm-booking')) setBookingBusy(context, false);
  else context.busy = false;
}

async function submitBooking(context) {
  const { showtime, seats } = context.detail;
  const tickets = seats.filter((seat) => context.picks.has(seat))
    .map((seat) => ({ seat, type: context.picks.get(seat) }));
  setBookingBusy(context, true);
  feedback('booking-feedback');
  try {
    const order = await api('bookings', { method: 'POST', body: { showtime, tickets } });
    if (booking !== context) return;
    byId('booking-step').textContent = '訂票完成';
    byId('booking-title').textContent = '訂票成功';
    byId('booking-show').textContent = '請保留訂單編號，日後可用它查詢訂單。';
    bookingBody.innerHTML = receipt(order, true);
    byId('booking-title').focus();
    orderResult = order;
    byId('order-id').value = order.id;
    renderOrderResult();
    refreshShows(day);
  } catch (error) {
    if (booking !== context) return;
    try {
      const latest = await api('showtimes/' + context.id);
      const sameSchedule = ['start', 'end', 'movieId', 'roomId'].every((key) => showtime[key] === latest.showtime[key]);
      context.picks = new Map([...context.picks].filter(([seat]) => sameSchedule && !latest.sold.includes(seat)));
      context.detail = latest;
      renderSeatLayout(context);
      byId('booking-title').focus();
    } catch {
      // Keep the current selection available when the update fails.
    }
    if (byId('booking-feedback')) feedback('booking-feedback', error.message);
  } finally {
    if (booking === context) finishBookingRequest(context);
  }
}

function receipt(order, success = false) {
  const { quote } = order;
  const heading = `<div class="pane-heading"><div><h3>${clean(order.movie)}</h3>
    <p class="receipt-meta">${clean(order.startsAt)} · ${clean(order.room)}</p></div>${statusPill(order.status)}</div>`;
  const orderCode = `<div class="order-code"><div><span>訂單編號</span><code>${clean(order.id)}</code></div>
    <button class="button secondary" type="button" data-copy="${clean(order.id)}">複製編號</button></div>`;
  const tickets = `<div class="receipt-tickets">${quote.tickets.map((ticket) =>
    `<div><span>${clean(ticket.seat)} · ${clean(ticket.type)}</span><span>${money(ticket.price)}</span></div>`).join('')}
    ${quote.discount ? `<div><span>內含早場折扣</span><span>−${money(quote.discount)}</span></div>` : ''}
    <div><strong>總金額</strong><strong>${money(quote.total)}</strong></div></div>`;
  const actions = success ? '<p><a class="button primary" href="#orders" id="go-to-order">查看訂單</a></p>'
    : order.canCancel ? `<p class="receipt-note">取消期限 ${clean(order.deadline)}（臺北時間）</p>
      <p><button class="button danger" type="button" data-cancel="${clean(order.id)}">取消訂單</button></p>`
    : order.status === 'CONFIRMED' ? '<p class="receipt-note">已超過取消期限。</p>' : '';
  return `<article class="receipt ${success ? '' : 'surface'}">${heading}${orderCode}${tickets}${actions}
    <p class="feedback" id="${success ? 'receipt-feedback-dialog' : 'receipt-feedback'}" role="status"></p></article>`;
}

function statusPill(status) {
  return `<span class="status-pill ${status === 'CANCELLED' ? 'cancelled' : ''}">${statusText(status)}</span>`;
}

function renderOrderResult() {
  byId('order-result').innerHTML = orderResult ? receipt(orderResult) : '';
}

async function lookup(id) {
  const submit = lookupForm.querySelector('button');
  submit.disabled = true;
  orderResult = null;
  renderOrderResult();
  feedback('lookup-error');
  try {
    orderResult = await api('orders/' + encodeURIComponent(id.trim()));
    renderOrderResult();
  } catch (error) {
    feedback('lookup-error', error.message);
  } finally {
    submit.disabled = false;
  }
}

async function copyOrder(button) {
  const feedbackId = dialog.contains(button) ? 'receipt-feedback-dialog' : 'receipt-feedback';
  try {
    await navigator.clipboard.writeText(button.dataset.copy);
    feedback(feedbackId, '已複製訂單編號。', false);
  } catch {
    const range = document.createRange();
    range.selectNodeContents(button.parentElement.querySelector('code'));
    const selection = window.getSelection();
    selection.removeAllRanges();
    selection.addRange(range);
    feedback(feedbackId, '已選取訂單編號，請使用裝置的複製功能。', false);
  }
}

async function cancelOrder(button) {
  if (!window.confirm('確定取消這筆訂單並釋出所有座位？')) return;
  button.disabled = true;
  const id = button.dataset.cancel;
  try {
    const updated = await api('orders/' + id + '/cancel', { method: 'POST', body: {} });
    if (orderResult?.id === id) {
      orderResult = updated;
      renderOrderResult();
      feedback('receipt-feedback', '訂單已取消，座位已釋出。', false);
    }
    await refreshShows(day);
  } catch (error) {
    if (orderResult?.id === id) feedback('receipt-feedback', error.message);
    button.disabled = false;
  }
}

function selectPane(name) {
  pane = name;
  for (const [key, id] of Object.entries(paneIds)) byId(id).hidden = name !== key;
  for (const button of document.querySelectorAll('[data-manage]')) {
    button.setAttribute('aria-pressed', button.dataset.manage === name);
  }
  if (catalog) refreshPane();
}

function refreshPane() {
  if (pane === 'schedule') loadSchedule();
  if (pane === 'orders') loadOrders();
  if (pane === 'sales') loadSales();
}

async function loadSchedule() {
  const date = byId('schedule-date').value;
  if (!date) return;
  feedback('schedule-list-feedback');
  try {
    const rows = await api('showtimes', { params: { date } });
    if (date !== byId('schedule-date').value) return;
    scheduleRows = rows;
    byId('schedule-list').innerHTML = rows.length ? table(['電影', '影廳', '時段', '可選席位', '操作'], rows.map((show) => [
      clean(getMovie(show.movieId).title), clean(getRoom(show.roomId).name),
      `${time(show.start)}–${time(show.end)}`, show.remaining,
      show.open ? `<button class="button secondary" type="button" data-edit="${clean(show.id)}">改期</button>
        <button class="button danger" type="button" data-remove="${clean(show.id)}">撤下</button>` : '已開演'
    ])) : '<p class="empty-state">這天尚無場次。</p>';
  } catch (error) {
    if (date === byId('schedule-date').value) {
      scheduleRows = [];
      byId('schedule-list').replaceChildren();
      feedback('schedule-list-feedback', error.message);
    }
  }
}

function table(headings, rows) {
  return `<div class="scroll-table" tabindex="0" role="region" aria-label="資料表"><table>
    <thead><tr>${headings.map((heading) => `<th scope="col">${heading}</th>`).join('')}</tr></thead>
    <tbody>${rows.map((row) => '<tr>' + row.map((cell) => `<td>${cell}</td>`).join('') + '</tr>').join('')}</tbody>
  </table></div>`;
}

function editSchedule(show) {
  editingId = show?.id;
  byId('editor-title').textContent = editingId ? '調整場次' : '新增場次';
  byId('schedule-submit').textContent = editingId ? '儲存調整' : '新增場次';
  byId('stop-editing').hidden = !editingId;
  editor.elements.movieId.value = show?.movieId ?? catalog.movies[0].id;
  editor.elements.roomId.value = show?.roomId ?? catalog.rooms[0].id;
  editor.elements.start.value = show?.start ?? byId('schedule-date').value + 'T16:30';
  feedback('schedule-feedback');
  if (show) editor.elements.movieId.focus();
}

async function saveSchedule() {
  const submit = byId('schedule-submit');
  submit.disabled = true;
  const body = Object.fromEntries(new FormData(editor));
  const id = editingId;
  feedback('schedule-feedback');
  try {
    await api(id ? 'showtimes/' + id : 'showtimes', { method: id ? 'PUT' : 'POST', body });
    byId('schedule-date').value = body.start.slice(0, 10);
    editSchedule();
    feedback('schedule-feedback', id ? '場次已調整。' : '場次已新增。', false);
    await Promise.all([loadSchedule(), refreshShows(day)]);
  } catch (error) {
    feedback('schedule-feedback', error.message);
  } finally {
    submit.disabled = false;
  }
}

async function removeSchedule(button) {
  const id = button.dataset.remove;
  if (!window.confirm('確定撤下這個放映場次？')) return;
  button.disabled = true;
  try {
    await api('showtimes/' + id, { method: 'DELETE', body: {} });
    if (editingId === id) editSchedule();
    await Promise.all([loadSchedule(), refreshShows(day)]);
    feedback('schedule-list-feedback', '場次已撤下。', false);
  } catch (error) {
    feedback('schedule-list-feedback', error.message);
    button.disabled = false;
  }
}

async function loadOrders() {
  const form = byId('order-filters');
  const submit = form.querySelector('button');
  if (submit.disabled) return;
  submit.disabled = true;
  const result = byId('manager-orders');
  feedback('manager-orders-feedback');
  try {
    const orders = await api('orders', { params: new FormData(form) });
    result.innerHTML = orders.length ? table(['場次', '狀態', '票數', '金額', '訂單'], orders.map((order) => [
      `${clean(order.movie)}<br><span class="receipt-meta">${clean(order.startsAt)}</span>`,
      statusPill(order.status), order.quote.tickets.length, money(order.quote.total),
      `<button class="button secondary" type="button" data-open-order="${clean(order.id)}">查看明細</button>`
    ])) : '<p class="empty-state">查無符合條件的訂單。</p>';
  } catch (error) {
    result.replaceChildren();
    feedback('manager-orders-feedback', error.message);
  } finally {
    submit.disabled = false;
  }
}

async function loadSales() {
  const date = byId('sales-date').value;
  if (!date) return;
  const result = byId('sales-result');
  feedback('sales-feedback');
  try {
    const sales = await api('sales', { params: { date } });
    if (date !== byId('sales-date').value) return;
    result.innerHTML = [
      ['應收金額', money(sales.revenue)], ['已售票券', sales.confirmedTickets],
      ['已確認訂單', sales.confirmedOrders], ['已取消訂單', sales.cancelledOrders],
      ['原價總額', money(sales.listPrice)], ['折扣總額', money(sales.discount)]
    ].map(([label, value]) => `<div class="sales-cell"><span>${label}</span><strong>${value}</strong></div>`).join('');
  } catch (error) {
    if (date === byId('sales-date').value) {
      result.replaceChildren();
      feedback('sales-feedback', error.message);
    }
  }
}

function hookEvents() {
  window.addEventListener('hashchange', openPage);
  $('.skip-link').addEventListener('click', (event) => {
    event.preventDefault();
    byId('main').focus();
  });
  for (const button of document.querySelectorAll('[data-week]')) {
    button.addEventListener('click', () => {
      if (catalog) refreshShows(addDays(day, Number(button.dataset.week) * 7));
    });
  }
  byId('date-strip').addEventListener('click', (event) => {
    const date = event.target.closest('[data-date]')?.dataset.date;
    if (date && date !== day) refreshShows(date);
  });
  byId('browse-date').addEventListener('change', (event) => {
    if (event.target.value) refreshShows(event.target.value);
  });
  for (const id of ['bookable-only', 'movie-filter']) {
    byId(id).addEventListener('change', () => {
      if (catalog && byId('movie-grid').getAttribute('aria-busy') !== 'true') renderMovies();
    });
  }
  byId('movie-grid').addEventListener('click', (event) => {
    const show = event.target.closest('[data-book]');
    if (show && byId('movie-grid').getAttribute('aria-busy') !== 'true') openBooking(show.dataset.book);
    if (event.target.id === 'retry-shows') {
      if (catalog) refreshShows(day);
      else initialize();
    }
  });
  byId('close-booking').addEventListener('click', () => dialog.close());
  dialog.addEventListener('cancel', (event) => { if (booking?.busy) event.preventDefault(); });
  dialog.addEventListener('close', () => { booking = null; });
  bookingBody.addEventListener('click', (event) => {
    if (booking?.busy) return;
    const seat = event.target.closest('[data-seat]');
    if (seat) changeSeat(booking, seat);
    if (event.target.id === 'recommend-seats') recommendSeats(booking);
    if (event.target.id === 'confirm-booking') submitBooking(booking);
    if (event.target.id === 'go-to-order') dialog.close();
  });
  bookingBody.addEventListener('change', (event) => {
    const { ticket } = event.target.dataset;
    if (ticket && booking.picks.has(ticket)) {
      booking.picks.set(ticket, event.target.value);
      updateTotals(booking);
    }
  });
  lookupForm.addEventListener('submit', (event) => {
    event.preventDefault();
    lookup(byId('order-id').value);
  });
  document.addEventListener('click', (event) => {
    const button = event.target.closest('button');
    if (!button) return;
    const data = button.dataset;
    if (data.copy) copyOrder(button);
    if (data.cancel) cancelOrder(button);
    if (data.manage) selectPane(data.manage);
    if (data.edit) editSchedule(scheduleRows.find((show) => show.id === data.edit));
    if (data.remove) removeSchedule(button);
    if (data.openOrder) {
      byId('order-id').value = data.openOrder;
      window.location.hash = 'orders';
      lookup(data.openOrder);
    }
  });
  byId('schedule-date').addEventListener('change', () => {
    if (!editingId && byId('schedule-date').value) editSchedule();
    loadSchedule();
  });
  byId('sales-date').addEventListener('change', loadSales);
  byId('stop-editing').addEventListener('click', () => editSchedule());
  editor.addEventListener('submit', (event) => {
    event.preventDefault();
    saveSchedule();
  });
  byId('order-filters').addEventListener('submit', (event) => {
    event.preventDefault();
    loadOrders();
  });
}

async function initialize() {
  try {
    const loadedCatalog = await api('catalog');
    const today = loadedCatalog.today;
    const tomorrow = addDays(today, 1);
    const [todayShows, tomorrowShows] = await Promise.all([today, tomorrow]
      .map((date) => api('showtimes', { params: { date } })));
    catalog = loadedCatalog;
    const useToday = !tomorrowShows.some(available) || (todayShows.some(available)
      && todayShows.length >= tomorrowShows.length);
    day = useToday ? today : tomorrow;
    byId('schedule-date').value = day;
    byId('sales-date').value = day;
    for (const movie of catalog.movies) {
      editor.elements.movieId.add(new Option(movie.title, movie.id));
      byId('movie-filter').add(new Option(movie.title, movie.id));
    }
    for (const room of catalog.rooms) editor.elements.roomId.add(new Option(room.name, room.id));
    editSchedule();
    await refreshShows(day, useToday ? todayShows : tomorrowShows);
    if (page === 'manage') refreshPane();
  } catch (error) {
    byId('movie-grid').innerHTML = `<p class="empty-state" role="alert">${clean(error.message)}
      <button class="button secondary" type="button" id="retry-shows">重試</button></p>`;
    feedback('schedule-list-feedback', error.message);
  }
}

hookEvents();
openPage();
initialize();
