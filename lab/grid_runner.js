const fs=require('fs'),path=require('path'),vm=require('vm');
const asset=fs.readFileSync(path.join(__dirname,'../app/src/main/assets/grid.html'),'utf8');
const script=asset.match(/<script>([\s\S]*?)<\/script>/)[1];
const runGrid=new Function('atob',script+'\nreturn (img,flat)=>gridRead(flat?flattenMRZ(img):img,GLYPH_TEMPLATES,\'auto\')')(x=>Buffer.from(x,'base64').toString('binary'));
const digit=s=>String([...s].reduce((a,c,i)=>a+(c==='<'?0:/\d/.test(c)?Number(c):c.charCodeAt(0)-55)*[7,3,1][i%3],0)%10);
const validDate=s=>/^\d{6}$/.test(s)&&[1900,2000].some(base=>{let y=base+Number(s.slice(0,2)),m=Number(s.slice(2,4)),d=Number(s.slice(4));let t=new Date(Date.UTC(y,m-1,d));return t.getUTCMonth()===m-1&&t.getUTCDate()===d});
function valid(raw){
 const l=raw.split('\n'),[a,b,c]=l,fmt=l.map(x=>x.length).join(',');
 if(!['44,44','36,36','30,30,30'].includes(fmt)||!l.every(x=>/^[A-Z0-9<]+$/.test(x)))return false;
 const chk=(s,d)=>/^\d$/.test(d)&&digit(s)===d, alpha=s=>/^[A-Z<]+$/.test(s);
 if(fmt==='30,30,30')return chk(a.slice(5,14),a[14])&&chk(b.slice(0,6),b[6])&&validDate(b.slice(0,6))&&chk(b.slice(8,14),b[14])&&validDate(b.slice(8,14))&&chk(a.slice(5)+b.slice(0,7)+b.slice(8,15)+b.slice(18,29),b[29])&&alpha(a.slice(0,5))&&alpha(b.slice(15,18))&&'FMX<'.includes(b[7])&&alpha(c)&&/[A-Z]/.test(c);
 const base=chk(b.slice(0,9),b[9])&&chk(b.slice(13,19),b[19])&&validDate(b.slice(13,19))&&chk(b.slice(21,27),b[27])&&validDate(b.slice(21,27))&&alpha(a)&&/[A-Z]/.test(a.slice(5))&&alpha(b.slice(10,13))&&'FMX<'.includes(b[20]);
 return base&&(fmt==='44,44'?((b.slice(28,42)==='<'.repeat(14)&&b[42]==='<')||chk(b.slice(28,42),b[42]))&&chk(b.slice(0,10)+b.slice(13,20)+b.slice(21,43),b[43]):chk(b.slice(0,10)+b.slice(13,20)+b.slice(21,35),b[35]));
}
if(process.argv[2]==='score'){
 const mf=JSON.parse(fs.readFileSync(process.argv[3])),results=JSON.parse(fs.readFileSync(process.argv[4])),map=new Map(mf.map(c=>[c.id,c]));
 const dist=(a,b)=>{let prev=Array.from({length:b.length+1},(_,i)=>i);for(let i=1;i<=a.length;i++){let cur=[i];for(let j=1;j<=b.length;j++)cur[j]=Math.min(cur[j-1]+1,prev[j]+1,prev[j-1]+(a[i-1]!==b[j-1]));prev=cur}return prev[b.length]};
 let rows=results.map(r=>{let c=map.get(r.id),exact=!!c.expected&&r.raw===c.expected,accepted=valid(r.raw)&&(r.penalty==null||r.penalty<.29);return {id:c.id,split:c.split,format:c.format,condition:c.condition,font:c.font,engine:r.engine,ms:r.ms,exact,accepted,character_errors:c.expected?dist(r.raw,c.expected):null}});
 fs.writeFileSync(process.argv[5],JSON.stringify(rows));process.exit();
}
const cases=JSON.parse(fs.readFileSync(process.argv[2])),results=[];
const profiles=[['grid-1100',1100,390000],['grid-1600',1600,700000],['grid-2000',2000,1000000],['grid-1100-flat',1100,390000],['grid-1600-flat',1600,700000]];
for(let c of cases){const gray=fs.readFileSync(c.gray);
 for(let [engine,width,area] of profiles){let scale=Math.min(1,width/c.w,Math.sqrt(area/(c.w*c.h))),w=Math.max(1,Math.round(c.w*scale)),h=Math.max(1,Math.round(c.h*scale));
 let data=new Uint8ClampedArray(w*h*4),st=performance.now();
 for(let y=0;y<h;y++)for(let x=0;x<w;x++){let sx=Math.min(c.w-1,(x+.5)/scale-.5),sy=Math.min(c.h-1,(y+.5)/scale-.5);let l=Math.max(0,Math.floor(sx)),t=Math.max(0,Math.floor(sy)),r=Math.min(c.w-1,l+1),b=Math.min(c.h-1,t+1),fx=Math.max(0,sx-l),fy=Math.max(0,sy-t);let g=(gray[t*c.w+l]*(1-fx)+gray[t*c.w+r]*fx)*(1-fy)+(gray[b*c.w+l]*(1-fx)+gray[b*c.w+r]*fx)*fy;let p=(y*w+x)*4;data[p]=data[p+1]=data[p+2]=g;data[p+3]=255;}
 let out=runGrid({width:w,height:h,data},engine.endsWith("-flat"));results.push({id:c.id,engine,raw:out.raw||'',penalty:out.penalty??1,ms:Math.round((performance.now()-st)*10)/10});}
}
fs.writeFileSync(process.argv[3],JSON.stringify(results));
