// Compose a 2:1 GitHub social card from the production demo and app graphics.
const sharp = require("sharp"), fs = require("node:fs")
const dir="docs/assets/"
const asset = file => fs.readFileSync(dir+file)
const text=(x,y,size,weight,color,copy,tracking=0,align="start")=>
  `<text x="${x}" y="${y}" font-size="${size}" fill="${color}" font-family="Helvetica Neue, Arial, sans-serif" font-weight="${weight}" letter-spacing="${tracking}" text-anchor="${align}">${copy}</text>`
const svg=(width,height,body)=> Buffer.from(`<svg xmlns="http://www.w3.org/2000/svg" width="${width}" height="${height}">${body}</svg>`)
async function face(check=false) {
  const center=(y,size,weight,color,copy,spacing=0)=>text(270,y,size,weight,color,copy,spacing,"middle")
  const pill=(x,y,width,height,radius,color)=>
    `<rect x="${x}" y="${y}" width="${width}" height="${height}" rx="${radius}" fill="${color}"/>`
  const blue="#b1bdff", mint="#72ecc4"
  const content=check ?
    center(97,39,650,blue,"Wake check",-1)+center(211,102,550,"white","3:00",-4)+
    center(273,31,400,"#adb2c4","Checking pulse + motion")+
    pill(86,344,368,116,58,mint)+center(416,38,600,"#0f1226","I’m awake",-1) :
    center(93,40,650,blue,"Alarms",-1)+center(147,31,400,mint,"Next Mon · 07:00")+
    pill(41,175,458,183,69,"#181927")+text(84,265,85,550,"white","07:00",-4)+
    text(84,320,33,400,blue,"Every day")+pill(353,241,111,51,26,blue)+
    '<circle cx="438" cy="266.5" r="23" fill="#121329"/>'+
    pill(81,377,378,115,58,blue)+center(448,38,600,"#0f1226","+ Add alarm",-1)
  return svg(540,540,'<circle cx="270" cy="270" r="270" fill="black"/>'+content)
}
async function build() {
  const dial=await face()
  const body=await sharp(asset("case.webp")).resize(760).composite([{input:dial,left:110,top:310}]).png().toBuffer()
  const product=await sharp(body).resize(530).extract({left:0,top:84,width:530,height:640}).png().toBuffer()
  const layer=svg(1280,640,`<defs><linearGradient id="blue"><stop stop-color="#b1bdff"/><stop offset="1" stop-color="#72ecc4"/></linearGradient></defs>`+
    text(125,100,35,700,"#fff","AdaptiveWake",-1.7)+
    text(68,257,88,700,"#fff","Wake during",-4.2)+text(68,351,88,700,"url(#blue)","light sleep.",-4.2)+
    text(72,433,30,400,"#e5e2ef","Set the days. Pick your wake window.",-.6)+
    text(72,473,30,400,"#e5e2ef","Your watch checks you’re up.",-.6)+
    text(72,574,18,600,"#b1bdff","WEAR OS   /   ANDROID COMPANION",2.5))
  const logo=await sharp(asset("mark.svg")).resize(44).png().toBuffer()
  await sharp(asset("sky-night.webp")).resize(1280,640,{fit:"fill"}).composite([
    {input:layer},{input:logo,left:69,top:67},{input:product,left:694,top:0}
  ]).jpeg({quality:94,mozjpeg:true}).toFile(dir+"cover.jpg")
  const check=await face(true)
  await sharp({create:{width:1140,height:580,channels:4,background:'#080910'}})
    .composite([{input:dial,left:16,top:20},{input:check,left:584,top:20}])
    .jpeg({quality:94,mozjpeg:true}).toFile(dir+"modes.jpg")
}
build().catch(e=>{console.error(e);process.exitCode=1})
