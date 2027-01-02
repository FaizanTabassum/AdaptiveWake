// Interactive examples only. Nothing is saved to the user's watch or phone.
const $ = id => document.getElementById(id)
const pad = value => String(value).padStart(2, "0")
const days = ["Mon","Tue","Wed","Thu","Fri","Sat","Sun"]
const masks = [127,31,96,0]
const presets = {127:"Every day",31:"Weekdays",96:"Weekends",0:"Once"}
const defaults = {time:420, days:127, window:30, snooze:5, enabled:true}
let alarms = [{...defaults}]
let selected = alarms[0], editing, draft, field, screen, timer, run
const clock = minutes => pad(Math.floor((minutes + 1440) % 1440 / 60)) + ":" + pad((minutes + 1440) % 60)
const repeat = mask => presets[mask] || days.filter((_,i) => mask & (1 << i)).join(" ")
const duration = seconds => seconds < 60 ? seconds + " sec" : Math.floor(seconds/60) + "m " + seconds%60 + "s"
function next(a, now) {
  if (!a.enabled) return null
  for (let i = 0; i <= 7; i++) {
    const at = new Date(now)
    at.setDate(now.getDate()+i)
    at.setHours(Math.floor(a.time/60),a.time%60,0,0)
    if (at > now && (!a.days || a.days & (1 << ((at.getDay()+6)%7)))) return at
  }
}
function button(label, css, click) {
  const b = document.createElement("button")
  b.textContent = label
  b.className = css
  b.onclick = click
  return b
}
function show(id, hint) {
  clearTimeout(timer)
  screen = id
  for (const name of ["home","editor","repeats","picker","morning"]) $(name).hidden = name !== id
  $(id).scrollTop = 0
  $("bezel").hidden = id !== "picker"
  $("homeTab").setAttribute("aria-pressed",id === "home")
  $("pickerTab").setAttribute("aria-pressed",["editor","picker","repeats"].includes(id))
  $("ringTab").setAttribute("aria-pressed",id === "morning")
  document.body.classList.toggle("ringing",false)
  $("hint").textContent = hint
}
function card(a, phone) {
  const row = document.createElement("div")
  row.className = phone ? "phone-line" : "alarm-card"
  const info = button("",a.enabled ? "alarm-info" : "alarm-info off", () => {
    edit(a)
    if (phone) focusWatch()
  })
  const time = document.createElement("b"), label = document.createElement("span")
  time.textContent = clock(a.time)
  label.textContent = repeat(a.days)
  info.setAttribute("aria-label","Edit " + time.textContent + " · " + label.textContent)
  info.append(time,label)
  const toggle = button("","switch",() => {
    a.enabled = !a.enabled
    selected = a.enabled ? a : alarms.find(other => other.enabled) || a
    home(clock(a.time) + (a.enabled ? " is on" : " is off"))
  })
  toggle.setAttribute("role","switch")
  toggle.setAttribute("aria-label","Alarm " + time.textContent)
  toggle.setAttribute("aria-checked",a.enabled)
  row.append(info,toggle)
  if (!phone) return row
  const panel = document.createElement("div"), meta = document.createElement("div")
  panel.className = "panel"
  meta.className = "phone-meta"
  meta.textContent = a.window + " min window   ·   Snooze " + a.snooze + " min"
  panel.append(row,meta)
  return panel
}
function home(message = "Interactive demo · Tap an alarm to edit") {
  show("home",message)
  const now = new Date()
  const sorted = alarms.map(a => ({a,at:next(a,now)})).sort((a,b) =>
    (a.at?.getTime() ?? Infinity) - (b.at?.getTime() ?? Infinity))
  const upcoming = sorted[0]
  const at = upcoming?.at
  const day = at && days[(at.getDay()+6)%7]
  $("emptyTime").hidden = $("emptyHint").hidden = alarms.length > 0
  $("nextAlarm").hidden = !alarms.length
  $("nextAlarm").textContent = at ? "Next  " + day + " · " + clock(upcoming.a.time) : "No alarms on"
  $("firstAlarm").replaceChildren(...sorted.slice(0,1).map(({a}) => card(a,false)))
  $("moreAlarms").replaceChildren(...sorted.slice(1).map(({a}) => card(a,false)))
  $("addAlarm").hidden = alarms.length >= 16
  $("phoneAdd").hidden = $("addAlarm").hidden
  $("tracking").hidden = !at
  if (at) $("wakeRange").textContent = clock(upcoming.a.time-upcoming.a.window) + " – " + clock(upcoming.a.time)
  $("phoneCards").replaceChildren(...sorted.map(({a}) => card(a,true)))
  if (!alarms.length) $("phoneCards").textContent = "Add your first alarm"
  const n = at ? Math.ceil((at-now)/60000) : 0
  $("mobileTarget").textContent = !at ? "No alarms on" : n >= 1440 ? "Wake by " + clock(upcoming.a.time)
    : "Wake in " + (n >= 60 ? Math.floor(n/60) + " h " : "") + n%60 + " min"
  $("phoneNext").textContent = at ? day + " · " + clock(upcoming.a.time) + " · " + repeat(upcoming.a.days) : "Set an alarm to get started."
  timeline()
}
function edit(source, pick = false) {
  editing = source
  draft = {...(source || defaults),enabled:true}
  if (pick) picker("hour")
  else editor()
}
function editor() {
  show("editor","Tap the time or repeat days · Scroll for more options")
  $("editTime").textContent = clock(draft.time)
  $("editDays").textContent = repeat(draft.days) + "  ›"
  $("editWindow").textContent = "Window · " + draft.window + " min"
  $("editSnooze").textContent = "Snooze · " + draft.snooze + " min"
  $("removeAlarm").hidden = !editing
}
$("saveAlarm").onclick = () => {
  if (editing) Object.assign(editing,draft)
  else alarms.push(draft)
  selected = editing || draft
  home(clock(selected.time) + " saved in the demo · " + repeat(selected.days))
}
$("cancelEdit").onclick = () => home()
$("removeAlarm").onclick = () => {
  alarms = alarms.filter(a => a !== editing)
  selected = alarms.find(a => a.enabled) || alarms[0] || {...defaults}
  home("Removed from the demo")
}
$("editSnooze").onclick = () => {
  draft.snooze = draft.snooze%15 + 5
  $("editSnooze").textContent = "Snooze · " + draft.snooze + " min"
}
$("editDays").onclick = () => {
  show("repeats","Choose a preset or scroll for individual days")
  const choices = masks.map(mask => {
    const b = button(repeat(mask),"pill",() => { draft.days = mask; editor() })
    b.setAttribute("aria-pressed",mask === draft.days)
    return b
  })
  $("presets").replaceChildren(...choices)
  $("dayChoices").replaceChildren(...days.map((day,i) => {
    const bit = 1 << i
    const b = button(day,"pill",() => {
      draft.days ^= bit
      b.setAttribute("aria-pressed",!!(draft.days & bit))
      choices.forEach((preset,j) => preset.setAttribute("aria-pressed",masks[j] === draft.days))
    })
    b.setAttribute("aria-pressed",!!(draft.days & bit))
    return b
  }))
}
$("daysDone").onclick = $("customDone").onclick = editor

// Match TimeActivity: tapping selects a wheel, turning changes only that field.
const wheels = ["hour","minute","minutes"]
function picker(name) {
  show("picker","Swipe the digits, scroll or use the arrow keys")
  field = name
  refreshPicker()
}
function refreshPicker() {
  const range = field === "minutes"
  $("pickerTitle").textContent = range ? "Wake window" : "Wake by · 24h"
  $("colon").hidden = range
  const values = [Math.floor(draft.time/60),draft.time%60,draft.window]
  wheels.forEach((id,i) => {
    $(id).hidden = (i === 2) !== range
    $(id).classList.toggle("active",field === id)
    $(id).setAttribute("aria-valuenow",values[i])
    $(id+"Value").textContent = pad(values[i])
  })
  $("pickerHint").textContent = range ? clock(draft.time-draft.window) + " – " + clock(draft.time) : "Turn bezel or swipe"
  $("acceptField").textContent = field === "hour" ? "Next" : "Done"
}
function turn(steps) {
  const wrap = (v,count) => ((v+steps)%count + count)%count
  if (field === "hour") draft.time = wrap(Math.floor(draft.time/60),24)*60 + draft.time%60
  else if (field === "minute") draft.time = Math.floor(draft.time/60)*60 + wrap(draft.time%60,60)
  else draft.window = (wrap(draft.window/15-1,4)+1)*15
  refreshPicker()
}
for (const id of wheels) {
  const wheel = $(id)
  let anchor
  wheel.onclick = wheel.onfocus = () => { field = id; refreshPicker() }
  wheel.onpointerdown = event => {
    wheel.setPointerCapture(event.pointerId)
    anchor = event.clientY
    field = id
    refreshPicker()
  }
  wheel.onpointermove = event => {
    if (!wheel.hasPointerCapture(event.pointerId)) return
    const stride = $("watchFace").clientWidth * .065
    const steps = Math.trunc((anchor-event.clientY)/stride)
    if (steps) { anchor -= stride*steps; turn(steps) }
  }
}
let lastScroll = -Infinity
$("picker").addEventListener("wheel", event => {
  if (!event.deltaY || event.ctrlKey) return
  event.preventDefault()
  if (event.timeStamp-lastScroll < 70) return
  lastScroll = event.timeStamp
  turn(event.deltaY > 0 ? -1 : 1)
},{passive:false})
$("demo").onkeydown = event => {
  if (event.key === "Escape" && screen !== "home") { home(); return }
  if (screen !== "picker") return
  const step = {ArrowUp:1,ArrowRight:1,ArrowDown:-1,ArrowLeft:-1}[event.key]
  if (step) { event.preventDefault(); turn(step) }
}
$("less").onclick = () => turn(-1)
$("more").onclick = () => turn(1)
$("acceptField").onclick = () => {
  if (field === "hour") { field = "minute"; refreshPicker() }
  else editor()
}
$("editTime").onclick = () => picker("hour")
$("editWindow").onclick = () => picker("minutes")
$("homeTab").onclick = () => home()
$("pickerTab").onclick = () => edit(alarms.includes(selected) ? selected : null,true)
$("emptyTime").onclick = $("addAlarm").onclick = () => edit(null,true)
$("phoneAdd").onclick = () => { edit(null,true); focusWatch() }

function timeline() {
  const latest = selected.time, length = selected.window, begin = latest-length
  const match = !$("still").checked
  const wake = match ? begin + Math.round(length*.6) : latest
  $("latest").value = clock(latest)
  $("window").value = String(length)
  $("sampleTime").textContent = clock(wake)
  $("reason").textContent = match ? "Likely light sleep" : "Fixed alarm"
  $("sampleDetails").textContent = match ? "Two consecutive matches" : "No clear match"
  $("first").textContent = clock(begin)
  $("last").textContent = clock(latest)
  $("marker").style.left = 100*(wake-begin)/length + "%"
  $("bars").replaceChildren(...Array.from({length:length*2},(_,i) => {
    const sample = document.createElement("i")
    const end = begin + (i+1)/2
    if (end > wake) sample.style.visibility = "hidden"
    const light = match && end <= wake && end > wake-1
    if (light) sample.className = "eligible"
    sample.style.height = (light ? 80 : 10+17*i%43) + "%"
    return sample
  }))
  return wake
}
$("latest").onchange = event => {
  if (event.target.value) {
    const [h,m] = event.target.value.split(":").map(Number)
    selected.time = h*60 + m
  }
  home()
}
$("window").onchange = () => { selected.window = Number($("window").value); home() }
$("still").onchange = () => home()
function focusWatch() { $("demo").scrollIntoView({block:"center"}) }
function start() {
  // Preview a single occurrence even when the example schedule is switched off.
  const first = timeline()
  run = {first, latest:selected.time, at:first, rings:0, snoozes:0, dismissals:0}
  ring()
}
function ring() {
  run.rings++
  show("morning",run.rings > 1 ? "Retry · Maximum sound and vibration on the watch" :
    "Silent demo · Dismiss starts a wake check")
  document.body.classList.toggle("ringing",true)
  $("ringHeading").textContent = run.rings > 1 ? "Ring " + run.rings : "Wake up"
  $("ringTime").textContent = clock(run.at)
  $("ringActions").hidden = false
  $("snooze").textContent = "Snooze · " + selected.snooze + " min"
  $("ringReason").textContent = run.first < run.latest ? "Light sleep" : "Wake by " + clock(run.latest)
  $("checkHint").hidden = true
}
function pause(checking) {
  if (checking) run.dismissals++
  else run.snoozes++
  const minutes = checking ? 3 : selected.snooze
  const wait = run.latest > run.at ? Math.min(minutes,run.latest-run.at) : minutes
  show("morning",checking ? "Demo · Wait 6 seconds to simulate a failed check" : "Demo · Snooze ends in 6 seconds")
  $("ringHeading").textContent = checking ? "Wake check" : "Snoozed"
  $("ringActions").hidden = true
  $("checkHint").hidden = false
  $("checkHint").textContent = checking ? "Checking pulse + motion" : "Until " + clock(run.at+wait)
  let ticks = 12
  function countdown() {
    if (!ticks) { run.at += wait; ring(); return }
    const seconds = Math.round(wait*60*ticks/12)
    run.elapsed = wait*60-seconds
    $("ringTime").textContent = Math.floor(seconds/60) + ":" + pad(seconds%60)
    ticks--
    timer = setTimeout(countdown,500)
  }
  countdown()
}
$("dismiss").onclick = () => pause(true)
$("snooze").onclick = () => pause(false)
$("awake").onclick = () => {
  const elapsed = $("ringActions").hidden ? run.elapsed : 0
  const ended = clock(run.at + Math.floor(elapsed/60))
  report(ended, (run.at-run.first)*60+elapsed, "Confirmed")
  $("previousWake").hidden = false
  $("lastWake").textContent = ended + " · Confirmed"
  if (!selected.days) selected.enabled = false
  home("Morning complete · " + run.rings + (run.rings === 1 ? " ring" : " rings") + " · See Mornings below")
  phoneTab(true)
}
$("ringTab").onclick = start
$("try").onclick = $("preview").onclick = () => { start(); focusWatch() }

function report(ended, seconds, result) {
  const history = [65,365,100,135,390,109,seconds]
  const max = Math.max(...history)
  const today = (new Date().getDay()+6)%7
  $("average").textContent = duration(Math.round(history.reduce((sum,v) => sum+v,0)/7))
  $("trend").replaceChildren(...history.map((value,i) => {
    const bar = document.createElement("i")
    bar.textContent = days[(today+i+1)%7]
    bar.className = i === 1 || i === 4 || (i === 6 && run.rings > 1) ? "again" : ""
    bar.style.setProperty("--bar",Math.max(4,Math.round(value*40/max)) + "px")
    bar.setAttribute("title",duration(value))
    return bar
  }))
  $("oneRing").textContent = (run.rings === 1 ? 5 : 4) + " of 7 finished after one ring"
  $("phoneWake").textContent = ended
  $("result").textContent = result
  $("duration").textContent = duration(seconds) + " to wake"
  $("counts").textContent = "Rings " + run.rings + "　Snoozes " + run.snoozes + "　Dismissals " + run.dismissals
  $("phoneReason").textContent = (run.first < run.latest ? "Light sleep" : "Fixed alarm") + " · Target " + clock(run.latest)
  $("phoneFirst").textContent = "First ring  " + clock(run.first)
}
function phoneTab(report) {
  $("phoneAlarms").hidden = report
  $("phoneReport").hidden = !report
  $("alarmsTab").setAttribute("aria-pressed",!report)
  $("reportTab").setAttribute("aria-pressed",report)
}
$("alarmsTab").onclick = () => phoneTab(false)
$("reportTab").onclick = () => phoneTab(true)
home()
run = {first:408,latest:420,rings:1,snoozes:0,dismissals:1}
report("06:51",180,"Estimated")
