// Simulated readings only. This page never schedules an alarm.
const $ = id => document.getElementById(id)
let latestTime = "07:00", state = "idle", timer
function clock(minutes) {
  const t = (minutes + 1440) % 1440
  return [Math.floor(t / 60), t % 60].map(v => String(v).padStart(2, "0")).join(":")
}
function render() {
  const [h, m] = latestTime.split(":").map(Number)
  const latest = h * 60 + m
  const length = Number($("window").value)
  const begin = latest - length
  const match = !$("still").checked
  const wake = match ? begin + Math.round(length * .6) : latest
  const ring = state === "ring", set = state === "set"
  $("intro").textContent = "Your watch estimates sleep stages from your heart rate. " +
    (match ? "If it spots light sleep at " + clock(wake) + ", it can wake you then. Otherwise it rings at " + latestTime + "." :
      "Without a clear light sleep signal from " + clock(begin) + ", it waits until " + latestTime + ".")
  document.body.classList.toggle("night", !match)
  document.body.classList.toggle("ringing", ring)
  document.querySelectorAll("[data-match]").forEach(el =>
    el.setAttribute("aria-pressed", (el.dataset.match === "yes") === match))
  $("mode").textContent = ring ? "Time to wake" : set ? "Alarm set" : "Light sleep"
  $("clock").textContent = clock(ring ? wake : latest)
  $("caption").textContent = ring ? (match ? "Likely light sleep" : "Latest wake time") : "Tomorrow · " + length + " min"
  $("action").textContent = ring ? "Dismiss" : set ? "Skip ahead" : "Set alarm"
  $("hint").textContent = ring ? (match ? "Demo · " + (latest - wake) + " min early" : "Demo · Fixed alarm") :
    set ? "Demo · Checking sleep from " + clock(begin) : "Interactive demo · Tap the time to edit"
  $("latest").value = latestTime
  $("sampleTime").textContent = clock(wake)
  $("reason").textContent = match ? "Likely light sleep" : "Fixed alarm"
  $("sampleDetails").textContent = match ? "Two consecutive matches" : "No clear match"
  $("first").textContent = clock(begin)
  $("last").textContent = latestTime
  $("range").style.inset = "0"
  $("marker").style.left = 100 * (wake - begin) / length + "%"
  const samples = Array.from({length: length * 2}, (_,i) => {
    const sample = document.createElement("i")
    const end = begin + (i + 1) / 2
    if (end > wake) sample.style.visibility = "hidden"
    const light = match && end <= wake && end > wake - 1
    if (light) sample.className = "eligible"
    sample.style.height = (light ? 80 : 10 + 17 * i % 43) + "%"
    return sample
  })
  $("bars").replaceChildren(...samples)
}
function reset() {
  clearTimeout(timer)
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
document.querySelectorAll("[data-match]").forEach(button => button.onclick = () => {
  $("still").checked = button.dataset.match === "no"
  reset()
})
$("try").onclick = $("preview").onclick = preview
$("window").onchange = $("still").onchange = () => reset()
$("clock").onclick = () => {
  reset()
  $("input").value = latestTime
  $("picker").returnValue = ""
  $("picker").showModal()
}
$("picker").onclose = () => {
  if ($("picker").returnValue !== "save") return
  latestTime = $("input").value
  reset()
}
$("latest").onchange = event => {
  if (event.target.value) latestTime = event.target.value
  reset()
}
render()
