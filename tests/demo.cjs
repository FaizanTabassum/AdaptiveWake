// Simulated DOM for the public alarm example. No browser, watch or timers required.
const fs = require('node:fs'), vm = require('node:vm'), assert = require('node:assert/strict')
const html = fs.readFileSync("docs/index.html","utf8")
const ids = [...html.matchAll(/ id="([^"]+)"/g)].map(m => m[1])
assert.equal(new Set(ids).size,ids.length)
const elements = Object.fromEntries(ids.map(id => [id,{
  style:{},checked:false,replaceChildren(...children){ this.children = children },
  scrollIntoView(){},showModal(){},setAttribute(key, value){ this[key] = value }
}]))
let scheduled
elements.window.value = "30"
const context = {document:{
  body:{classList:{toggle(){}}},getElementById(id){return elements[id]},
  createElement(){return {style:{}}},querySelectorAll(){return []}
},clearTimeout(){ scheduled = null },setTimeout(fn){ scheduled = fn; return 2 }}
vm.runInNewContext(fs.readFileSync("docs/demo.js","utf8"),context)
assert.equal(elements.sampleTime.textContent,"06:48")
elements.action.onclick()
assert.equal(elements.action.textContent,"Skip ahead")
elements.action.onclick()
assert.equal(elements.clock.textContent,"06:48")
elements.action.onclick()
assert.equal(elements.action.textContent,"I’m awake")
scheduled()
assert.equal(elements.mode.textContent,"Ring 2")
assert.equal(elements.clock.textContent,"06:51")
elements.action.onclick()
elements.action.onclick()
assert.equal(elements.action.textContent,"Replay")
assert.equal(scheduled,null)
elements.still.checked = true
elements.still.onchange()
assert.equal(elements.sampleTime.textContent,"07:00")
elements.clock.onclick()
elements.input.value = '00:03'
elements.picker.returnValue = 'save'
elements.picker.onclose()
assert.equal(elements.clock.textContent,"00:03")
assert.equal(elements.first.textContent,"23:33")
elements.alarmsTab.onclick()
assert.equal(elements.phoneAlarms.hidden,false)
assert.equal(elements.mobileTarget.textContent,"00:03")
elements.reportTab.onclick()
assert.equal(elements.phoneReport.hidden,false)
assert.equal(elements.phoneWake.textContent,"00:06")
console.log('Watch and companion simulation checks passed')
