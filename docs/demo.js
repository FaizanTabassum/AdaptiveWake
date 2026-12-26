// A local illustration of the two policies. This page never schedules an alarm.
const $ = id => document.getElementById(id)
const times = { deadline: "07:00", recovery: "09:00" }
let mode = "deadline", state = "idle", timer
function clock(minutes) {
  const t = (minutes + 1440) % 1440
  return [Math.floor(t / 60), t % 60].map(v => String(v).padStart(2, "0")).join(":")
}
function example() {
  const [hours, minutes] = times[mode].split(":").map(Number)
  const latest = hours * 60 + minutes
  const quiet = $("still").checked, recovery = mode === "recovery"
  const length = recovery ? 60 : Number($("window").value)
  // Recovery assumes sleep onset 9h45 before the backup and 30m awake.
  // The example chart zooms in on the final two hours.
  const end = latest - (recovery ? 15 : 0)
  const begin = end - length
  const wake = quiet ? end : begin + Math.round(length * .6)
  return {latest, begin, end, wake, recovery, quiet, length}
}
function render() {
  const {latest, begin, end, wake, recovery, quiet, length} = example()
  const label = recovery ? "Recovery" : "Deadline"
  const ring = state === "ring", set = state === "set"
  const by = clock(latest)
  const early = recovery ? "after 8 hours of estimated sleep" : "from " + clock(begin)
  $("intro").textContent = recovery ?
    "Wear your watch to bed. After 8 hours of estimated sleep, it can wake you when you start to stir. If you stay still, it rings at 9 hours of sleep or " + by + ", whichever comes first." :
    "Set your alarm for " + by + ". From " + clock(begin) + ", your watch checks for wrist movement. " +
    (quiet ? "If you stay still, the alarm waits until " + by + "." :
      "If you start stirring at " + clock(wake) + ", it can ring then. Stay still and it waits until " + by + ".")
  document.body.classList.toggle("night", recovery)
  document.body.classList.toggle("ringing", ring)
  document.querySelectorAll("[data-mode]").forEach(el => el.setAttribute("aria-pressed", el.dataset.mode === mode))
  $("mode").textContent = ring ? "Time to wake" : label + (set ? " · Set" : "")
  $("clock").textContent = clock(ring ? wake : latest)
  $("caption").textContent = ring ? (quiet ? (recovery ? "9h estimated sleep" : "Latest wake time") : "Waking movement") :
    "Tomorrow · " + (recovery ? "8–9h of sleep" : length + " min")
  $("action").textContent = ring ? "Dismiss" : set ? "Wake now" : "Set alarm"
  $("hint").textContent = ring ?
    "Demo · " + (quiet ? (recovery ? "9 hours of sleep" : "No movement") : "Movement detected") + " · " +
      (wake === latest ? "On time" : (latest - wake) + " min early") :
    set ? "Demo · Checking for movement " + early : "Interactive demo · Tap the time to edit"
  $("latest").value = times[mode]
  $("windowLabel").hidden = recovery
  $("goal").hidden = !recovery
  $("sampleTitle").textContent = label
  $("sampleTime").textContent = clock(wake)
  $("reason").textContent = quiet ? (recovery ? "Sleep goal reached" : "Fixed alarm") : "Movement detected"
  $("sampleDetails").textContent = recovery ?
    "Estimated sleep " + (quiet ? "9h" : "8h 36m") + " · 30m awake" :
    (quiet ? "No earlier signal" : (latest - wake) + " min before your latest time")
  $("first").textContent = clock(latest - 120)
  $("last").textContent = clock(latest)
  $("range").style.left = 100 * (1 - (latest - begin)/120) + "%"
  $("range").style.right = 100 * (latest - end)/120 + "%"
  $("marker").style.left = 100 * (1 - (latest - wake)/120) + "%"
  const samples = Array.from({length:48}, (_,i)=>{
    const sample = document.createElement("i")
    const t = latest - 120 + i * 2.5 + 1.25
    if (t >= begin && t <= end) sample.className = "eligible"
    const burst = quiet ? 0 : 72 * Math.exp(-((t - wake)**2) / 40)
    sample.style.height = 8 + burst + (17 * i % 13) + "%"
    return sample
  })
  $("bars").replaceChildren(...samples)
}
function reset(next = mode) {
  clearTimeout(timer)
  mode = next
  state = "idle"
  render()
}
function play() {
  clearTimeout(timer)
  state = "set"
  render()
  timer = setTimeout(() => { state = "ring"; render() }, 3500)
}
function preview() {
  $("demo").scrollIntoView({block:"center"})
  play()
}
$("action").onclick = () => {
  if (state === "idle") return play()
  if (state === "ring") return reset()
  clearTimeout(timer)
  state = "ring"
  render()
}
document.querySelectorAll("[data-mode]").forEach(button=>button.onclick=()=>reset(button.dataset.mode))
$("mode").onclick = () => reset(mode === "deadline" ? "recovery" : "deadline")
$("try").onclick = $("preview").onclick = preview
$("window").onchange = $("still").onchange = () => reset()
$("clock").onclick = () => {
  reset()
  $("input").value = times[mode]
  $("picker").returnValue = ""
  $("picker").showModal()
}
$("picker").onclose = () => {
  if ($("picker").returnValue !== "save") return
  times[mode] = $("input").value
  reset()
}
$("latest").onchange = event => {
  if (event.target.value) times[mode] = event.target.value
  reset()
}
render()
