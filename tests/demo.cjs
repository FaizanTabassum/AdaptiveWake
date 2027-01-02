// Exercise the public demo with a simulated DOM and clock.
const fs = require("node:fs"), vm = require("node:vm"), assert = require("node:assert/strict")
const html = fs.readFileSync("docs/index.html","utf8")
const ids = [...html.matchAll(/ id="([^"]+)"/g)].map(m => m[1])
assert.equal(new Set(ids).size,ids.length)
function element() {
  return {
    children:[], checked:false,
    style:{setProperty(k,v){this[k] = v}},classList:{toggle(){}},
    append(...items){this.children.push(...items)},
    replaceChildren(...items){this.children = items},
    scrollIntoView(){},setAttribute(key,value){this[key] = String(value)},
    addEventListener(key,fn){this["on"+key] = fn}
  }
}
const el = Object.fromEntries(ids.map(id => [id,element()]))
let scheduled
const context = {document:{body:element(),getElementById(id){return el[id]},createElement:element},
  clearTimeout(){ scheduled = null },setTimeout(fn){ scheduled = fn; return 2 }}
vm.runInNewContext(fs.readFileSync("docs/demo.js","utf8"),context)
const tap = (...ids) => ids.forEach(id => el[id].onclick())
const tick = () => {const fn = scheduled; scheduled = null; fn()}
const finishTimer = () => { for(let i=0;i<12;i++) tick() }
const first = () => el.firstAlarm.children[0].children
assert.equal(el.sampleTime.textContent,"06:48")
assert.equal(first()[0].children[0].textContent,"07:00")
first()[1].onclick()
assert.equal(first()[1]["aria-checked"],"false")
assert.equal(el.mobileTarget.textContent,"No alarms on")
first()[1].onclick()
first()[0].onclick()
assert.equal(el.editor.hidden,false)
tap("editTime","more","acceptField","less","acceptField")
assert.equal(el.editTime.textContent,"08:59")
tap("editDays")
el.presets.children[1].onclick()
tap("editWindow","more","acceptField","editSnooze","saveAlarm")
assert.equal(first()[0].children[1].textContent,"Weekdays")
assert.equal(el.latest.value,"08:59")
assert.equal(el.window.value,"45")
assert.match(el.phoneCards.children[0].children[1].textContent,/10 min/)
tap("addAlarm","acceptField","acceptField","saveAlarm")
assert.equal(el.moreAlarms.children.length,1)
tap("pickerTab","acceptField","acceptField","removeAlarm")
assert.equal(el.moreAlarms.children.length,0)
tap("pickerTab","more","acceptField","acceptField","cancelEdit")
assert.equal(el.latest.value,"08:59")
el.latest.onchange({target:{value:"00:03"}})
assert.equal(el.first.textContent,"23:18")
assert.equal(el.sampleTime.textContent,"23:45")
tap("try","dismiss")
assert.equal(el.ringTime.textContent,"3:00")
finishTimer()
assert.equal(el.ringHeading.textContent,"Ring 2")
assert.equal(el.ringTime.textContent,"23:48")
tap("snooze")
finishTimer()
assert.equal(el.ringTime.textContent,"23:58")
tap("snooze")
assert.equal(el.ringTime.textContent,"5:00") // Capped by midnight-crossing deadline
finishTimer()
assert.equal(el.ringTime.textContent,"00:03")
tap("dismiss")
tick()
tap("awake")
assert.equal(scheduled,null)
assert.equal(el.result.textContent,"Confirmed")
assert.match(el.counts.textContent,/Rings 4.*Snoozes 2.*Dismissals 2/)
assert.equal(el.duration.textContent,"18m 15s to wake")
el.still.checked = true
el.still.onchange()
assert.equal(el.sampleTime.textContent,"00:03")
tap("preview","dismiss","homeTab")
assert.equal(scheduled,null)
tap("alarmsTab")
assert.equal(el.phoneAlarms.hidden,false)
tap("reportTab")
assert.equal(el.phoneReport.hidden,false)
tap("pickerTab","acceptField","acceptField","removeAlarm")
assert.equal(el.emptyTime.hidden,false)
tap("emptyTime","acceptField","acceptField","saveAlarm")
assert.equal(el.emptyTime.hidden,true)
assert.equal(el.latest.value,"07:00")
console.log("Passed watch list, picker, save, toggle, repeat, snooze, wake checks and phone demo")
