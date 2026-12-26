// AdaptiveWake's original landscape, shared by the Wear OS and web front ends.
// Regenerate with Node and sharp. Production builds use the checked-in assets.
const sharp = require("sharp"), fs = require("node:fs")
const dir = "docs/assets/", res = "wear/src/main/res/drawable-nodpi/"
const svg = (w,h,body)=>Buffer.from(`<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}" viewBox="0 0 ${w} ${h}">${body}</svg>`)
const list=(n,fn)=>Array.from({length:n},(_,i)=>fn(i)).join("")
function gradient(id,colors,attr='x2="0" y2="1"',type="linear") {
  return `<${type}Gradient id="${id}" ${attr}>${colors.map((c,i)=>{
    const [color,pos,alpha=1] = c.split(" ")
    return `<stop stop-color="#${color}" stop-opacity="${alpha}" offset="${pos||i/(colors.length-1)}"/>`
  }).join("")}</${type}Gradient>`
}
const rect=(x,y,w,h,c,r=0)=>`<rect x="${x}" y="${y}" width="${w}" height="${h}" rx="${r}" fill="${c}"/>`
const circle=(x,y,r,c)=>`<circle cx="${x}" cy="${y}" r="${r}" fill="${c}"/>`
const mark=`<g fill="none" stroke="#ffb287" stroke-width="3.2" stroke-linecap="round"><path d="M5 25h34M10 25a12 12 0 0 1 24 0M10 32h24M17 39h10M22 3v3M5.5 10l2.4 2.4M38.5 10l-2.4 2.4"/></g>`
fs.writeFileSync(dir+"mark.svg",svg(44,44,mark))

async function art(night,wide) {
  let seed=676
  const rnd=()=> (seed=seed*16807%2147483647)/2147483647
  const w=wide?1920:540,h=wide?1050:540
  const x=wide?1350:270, y=wide?717:118, radius=wide?126:40
  const sky=night?["07091a 0","203268 .48","9c9bff .97"]:["0b0d23 0","453465 .40","e07d89 .81","ffbf83 1"]
  const light=night?["cbe5ff 0","7ba5fa .34 .7","6c7aff 1 0"]:["fff3a1 0","ffaf6c .25 .9","ffa08d .53 .58","e381b1 1 0"]
  const ridge=night?["7778bc","515796","343875","242753","121734","0b0e22"]:["cf7b82","aa5c74","7b4767","4b3455","2c2543","18182f"]
  const floor=wide?"#080910":"#070914"
  const horizon=y+radius*.91
  const bottom=wide?990:232
  const rw=wide?1220:420
  let scene=`<defs>
    ${gradient("sky",sky)}${gradient("sun",["fff7cd","ffe4a0"])}
    ${gradient("flare",light,'cx=".5" cy=".5" r=".5"',"radial")}
    ${gradient("fade",["080910 0 0","080910 .65 .82","080910 1"])}
    ${gradient("ink",["080910 0 .98","080910 .27 .93","080910 .61 .13","080910 1 0"],'x2="1" y2="0"')}
    ${gradient("ink2",["070914 0 0","070914 1"])}
    <mask id="orb">${circle(x,y,radius,"white")}${night?circle(x+radius*.41,y-radius*.37,radius*.9,"black"):""}</mask></defs>`
  scene+=rect(0,0,w,h,floor)+rect(0,0,w,horizon+8,"url(#sky)")
  scene+=`<ellipse cx="${x}" cy="${y}" rx="${rw*.62}" ry="${wide?620:170}" fill="url(#flare)"/>`
  scene+=list(wide?780:100,()=>`<circle cx="${rnd()*w}" cy="${rnd()*y}" r="${rnd()*1.45+.35}" opacity="${.18+rnd()*.65}" fill="#fffaeb"/>`)
  scene+=list(wide?4:3,i=>`<circle cx="${x}" cy="${y}" r="${radius*(1.58+i*.77)}" fill="none" stroke="#ffeacc" stroke-opacity=".24" stroke-width=".8"/>`)
  scene+=list(wide?5:3,i=>`<path d="M0 -9Q0 0 7 0Q0 0 0 9Q0 0 -7 0Q0 0 0 -9" fill="#fff" transform="translate(${x+(i%2?1:-1)*radius*(1.9+rnd()*.98)} ${y-(rnd()*.8+.55)*radius}) scale(${rnd()*.66+.36})"/>`)
  if(!wide)scene+=`<g mask="url(#orb)">${circle(x,y,radius,night?"#edfbff":"url(#sun)")}</g>`
  for(let layer=0;layer<6;layer++) {
    const step=wide?4:2, a=wide?54:16
    const level=horizon+(layer-1)*a*.81
    let path=''
    const waves=Array.from({length:9},()=>rnd()*6.28)
    for(let u=0;u<=w;u+=step){
      const d=(u-x)/(wide?660:200)
      let height=level- Math.min(1,Math.abs(d))*a*(1.25+layer*.11)
      waves.forEach((phase,i)=>height+=Math.sin(d*3.9*1.89**i+phase)*a*.47*(.56**i))
      path+='L'+u+' '+Math.round(height)
    }
    scene+=`<path d="M0 ${h}${path}V${h}Z" fill="#${ridge[layer]}"/>`
  }
  if(!wide) {
    scene+=rect(0,138,w,bottom-138,"url(#ink2)")+rect(0,bottom,w,h-bottom,floor)
    scene+=`<g transform="translate(270 270)">${list(120,i=>{
      if(i>46&&i<74)return ""
      return `<path transform="rotate(${3*i})" d="M0 -257v${i%5===0?10:4}" stroke="#fff3eb" stroke-width="${i%5===0?2.6:2}" opacity="${i%5===0?.66:.31}"/>`
    })}</g><path d="M257 489l13 11 13-11" stroke="#ced0df" stroke-width="5.5" stroke-linecap="round" stroke-linejoin="round" fill="none"/>`
  }else{
    scene+=rect(0,0,w,h,"url(#ink)")+rect(0,760,w,290,"url(#fade)")
  }
  const name=(wide?'sky-':'')+(night?'night':'dawn')+'.webp'
  const {data,info}=await sharp(svg(w,h,scene)).removeAlpha().raw().toBuffer({resolveWithObject:true})
  for(let i=0;i<data.length;i+=3){
    const n=(rnd()-.5)*(wide?7:4)
    for(let c=0;c<3;c++)data[i+c]=Math.min(255,Math.max(0,data[i+c]+n))
  }
  await sharp(data,{raw:info}).webp({quality:92}).toFile(dir+name)
  if(!wide)fs.copyFileSync(dir+name,res+name)
}
;(async()=>{for(const n of [false,true])for(const w of [false,true])await art(n,w)})()
