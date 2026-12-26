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

// Machined case and textile band, drawn separately from the interactive face.
function hardware() {
  const metal=["1c1b23","9c9393 .08","383944 .13","171821 .3","50535d .52","111218 .72","393e51 .91","878893 .98","18191f"]
  const defs=gradient("shell",metal,'x2=".85" y2="1"')+gradient("strap",["12131a","555761 .05","2b2b35 .11","18181f .28","30313b .67","15161e .87","383843 .95","080911"],'x2="1" y2="0"')+
    gradient("metal",["888690","222430 .15","040507 .35","515463 .68","17181e .83","f4e3da .98","282933"],'x2="1" y2=".35"')+
    gradient("shade",["0a0914 0 .28","080810 .09 .08","030408 .22 .97","020207 .78 .99","04040a .91 .13","090710 1 .33"])+
    gradient("glass",["16161d","010206 .91","373741 .95","121218 1"],'cx=".5" cy=".5" r=".5"','radial')
  const band=`<g transform="rotate(13)">${rect(-165,-538,330,1076,"url(#strap)",43)}
    <rect x="-158" y="-534" rx="40" width="316" height="1068" fill="url(#weave)"/>
    ${list(2,i=>`<path d="M${i?143:-143} -501v1002" stroke="#a9a6b3" stroke-dasharray="13 8" stroke-width="3" stroke-opacity=".49"/>`)}
    ${rect(-166,-538,332,1076,"url(#shade)",42)}
    ${list(2,i=>`<g transform="rotate(${i*180})"><path d="M-201 -219l12 -122Q-186 -368 -158 -363L-148 -293H148L158 -363Q186 -368 189 -341L201 -219Z" fill="url(#shell)" stroke="#666673" stroke-width="2"/></g>`)}
    ${list(2,i=>`<g transform="rotate(${i?26:-26})">${rect(292,-59,55,118,"url(#shell)",14)}${rect(327,-43,22,86,"#090a0f",9)}${rect(331,-41,17,82,i?"#363845":"#c55745",8)}${rect(337,-39,10,78,"url(#metal)",4)}</g>`)}</g>`
  let ring = circle(0,0,335,"url(#shell)")+circle(0,0,329,"url(#metal)")+circle(0,0,323,"#08090d")+
    list(240,i=>`<path transform="rotate(${1.5*i})" d="M0 -324v10" stroke="#${i%2===0?'31313b':'9c9ca6'}" stroke-width="2.6" opacity="${.45+.31*Math.sin(i*.083)}"/>`)+
    circle(0,0,316,"url(#shell)")+circle(0,0,312,"url(#glass)")+
    list(60,i=>`<g transform="rotate(${i*6})"><path d="M0 -309v${i%5?7:9}" stroke="#b8b7bd" opacity=".85" stroke-width="${i%5?1.25:2.2}"/>${i%5?"":i===0?'<path d="M-6 -296H6L0 -285Z" fill="#ffbc92"/>':`<text fill="#cfccd0" font-family="Arial" font-size="14" letter-spacing="1" text-anchor="middle" y="-284">${String(i).padStart(2,"0")}</text>`}</g>`)+
    circle(0,0,279,'url(#metal)')+circle(0,0,277,'#020206')+circle(0,0,270,'#17171d')
  return svg(760,1160,`<defs>${defs}<pattern id="weave" patternUnits="userSpaceOnUse" width="8" height="10"><path d="M-2 3L2 7M2 -3L10 5M6 11l4 4" stroke="#000" stroke-width="3" opacity=".55"/><path d="M2 4L6 0M-2 10L2 6M6 10L10 6" stroke="#aca8af" stroke-width="2" opacity=".22"/></pattern></defs><g transform="translate(380 580)">${band}${ring}</g>`)
}
sharp(hardware(),{density:144}).webp({quality:94}).toFile(dir+'case.webp')
