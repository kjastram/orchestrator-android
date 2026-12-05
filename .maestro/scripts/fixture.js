// Test data for one flow, through the local dev backend (host side, 127.0.0.1:8000).
// 1. Deletes leftovers from earlier runs: top-level todos titled "E2E ..." and events
//    titled "E2E ..." / "Maestro ..." within +-30 days.
// 2. If TITLE is set, creates that todo. DUE_DAYS (0 = today, 1 = tomorrow) and DUE_TIME
//    ("HH:MM") are optional.
// Outputs: output.title, output.month (e.g. "December", for date pickers).
var B = 'http://127.0.0.1:8000';
var login = http.post(B + '/auth/login', {
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ username: 'admin', password: 'devpass' })
});
if (!login.ok) throw 'login failed: ' + login.status;
var H = { 'Authorization': 'Bearer ' + json(login.body).access_token, 'Content-Type': 'application/json' };

function pad(n) { return (n < 10 ? '0' : '') + n; }
function ymd(d) { return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()); }
function isFixture(t) { return t && (t.indexOf('E2E ') === 0 || t.indexOf('Maestro ') === 0); }

var tasks = json(http.get(B + '/api/tasks?include_done=true', { headers: H }).body);
for (var i = 0; i < tasks.length; i++) {
  if (isFixture(tasks[i].title)) http.request(B + '/api/tasks/' + tasks[i].id, { method: 'DELETE', headers: H });
}

var now = new Date();
var from = new Date(now.getTime() - 30 * 86400000), to = new Date(now.getTime() + 30 * 86400000);
var ev = http.get(B + '/api/calendar/events?start=' + ymd(from) + 'T00:00:00Z&end=' + ymd(to) + 'T00:00:00Z', { headers: H });
if (ev.ok) {
  var events = json(ev.body).events || [];
  for (var j = 0; j < events.length; j++) {
    var e = events[j];
    if (isFixture(e.title)) {
      http.request(B + '/api/calendar/events/' + e.calendar_id + '/' + e.id, { method: 'DELETE', headers: H });
    }
  }
}

if (typeof TITLE !== 'undefined' && TITLE) {
  var body = { title: TITLE };
  if (typeof DUE_DAYS !== 'undefined' && DUE_DAYS !== '') {
    body.due_date = ymd(new Date(now.getFullYear(), now.getMonth(), now.getDate() + parseInt(DUE_DAYS, 10)));
  }
  if (typeof DUE_TIME !== 'undefined' && DUE_TIME) body.due_time = DUE_TIME;
  var r = http.post(B + '/api/tasks', { headers: H, body: JSON.stringify(body) });
  if (!r.ok) throw 'create task failed: ' + r.status + ' ' + r.body;
  output.title = TITLE;
}
var months = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August',
  'September', 'October', 'November', 'December'];
output.month = months[now.getMonth()];
