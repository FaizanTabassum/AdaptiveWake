// Compose a 2:1 GitHub social card from the production demo and app graphics.
const sharp = require("sharp"), fs = require("node:fs")
const dir="docs/assets/"
const asset = file => fs.readFileSync(dir+file)
const text=(x,y,size,weight,color,copy,tracking=0,align="start")=>
  `<text x="${x}" y="${y}" font-size="${size}" fill="${color}" font-family="Helvetica Neue, Arial, sans-serif" font-weight="${weight}" letter-spacing="${tracking}" text-anchor="${align}">${copy}</text>`
const svg=(width,height,body)=> Buffer.from(`<svg xmlns="http://www.w3.org/2000/svg" width="${width}" height="${height}">${body}</svg>`)
async function face(night=false) {
  const layer=svg(540,540,
    text(270,188,28,700,night?"#b1bdff":"#ffb589",night?"RECOVERY":"DEADLINE",4,"middle")+
    text(265,286,108,600,"#fff",night?"09:00":"07:00",-5,"middle")+
    text(270,333,29,400,"#d2d2e3",night?"Tomorrow · 8–9h of sleep":"Tomorrow · 30 min",0,"middle")+
    `<rect x="120" y="362" width="300" height="110" rx="55" fill="${night?"#b1bdff":"#ffb589"}"/>`+
    text(270,430,39,600,"#13121a","Set alarm",-.7,"middle"))
  return sharp(asset(night?"night.webp":"dawn.webp")).composite([{input:layer},{input:svg(540,540,'<circle cx="270" cy="270" r="270" fill="white"/>'),blend:"dest-in"}]).png().toBuffer()
}
async function build() {
  const dial=await face()
  const body=await sharp(asset("case.webp")).resize(760).composite([{input:dial,left:110,top:310}]).png().toBuffer()
  const product=await sharp(body).resize(530).extract({left:0,top:84,width:530,height:640}).png().toBuffer()
  const layer=svg(1280,640,`<defs><linearGradient id="pink"><stop stop-color="#ffb589"/><stop offset="1" stop-color="#f393ac"/></linearGradient></defs>`+
    text(125,100,35,700,"#fff","AdaptiveWake",-1.7)+
    text(68,277,94,700,"#fff","Wake up",-4.8)+text(68,374,94,700,"url(#pink)","on your time.",-4.8)+
    text(72,453,29,400,"#d6d5e1","A motion-aware alarm for Wear OS",-.6)+
    text(72,567,18,600,"#ffbb9d","DEADLINE   /   RECOVERY",2.9))
  const logo=await sharp(asset("mark.svg")).resize(44).png().toBuffer()
  await sharp(asset("sky-dawn.webp")).resize(1280,640,{fit:"fill"}).composite([
    {input:layer},{input:logo,left:69,top:67},{input:product,left:694,top:0}
  ]).jpeg({quality:94,mozjpeg:true}).toFile(dir+"cover.jpg")
  const moon=await face(true)
  await sharp({create:{width:1140,height:580,channels:4,background:'#080910'}})
    .composite([{input:dial,left:16,top:20},{input:moon,left:584,top:20}])
    .jpeg({quality:94,mozjpeg:true}).toFile(dir+"modes.jpg")
}
build().catch(e=>{console.error(e);process.exitCode=1})
