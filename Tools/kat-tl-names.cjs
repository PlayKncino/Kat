// Port of Tools/tl_method_names.py (run from the repo root)
const fs=require('fs'),cp=require('child_process');
const check=process.argv.includes('--check');
const names={};for(const l of fs.readFileSync('Tools/old_method_names.txt','utf8').split(/\r?\n/)){if(!l.trim()||l.startsWith('#'))continue;const [a,b]=l.split(/\s+/);names[a]=b;}
const IMPORT='import org.telegram.tlgen.*;',RESP='TLGen_Bool.',RIMP='import org.telegram.tgnet.TLEnumObject;';
const simple=new Set(Object.keys(names).map(o=>o.split('.')[1]).filter(x=>x.startsWith('TL_')));
const N=String.raw`(?<![\w$.])(?:org\.telegram\.tgnet\.(?:tl\.)?)?(TLRPC|TL_\w+)\.(\w+)\b`;
const mention=new RegExp(N,'g'),checkType=new RegExp(String.raw`\binstanceof\s+`+N,'g'),checkResp=new RegExp(String.raw`\b([\w.]+)\s+instanceof\s+`+N,'g'),create=new RegExp(String.raw`\bnew\s+`+N+String.raw`\(\)`,'g');
function addImport(lines,name){if(lines.includes(name))return;const imps=lines.map((l,i)=>l.startsWith('import ')&&!l.startsWith('import static ')?i:-1).filter(i=>i>=0);const before=imps.filter(i=>lines[i]<name);let at;
 if(before.length&&imps.length){const tg=imps.filter(i=>lines[i].startsWith('import org.telegram.tgnet.'));at=(tg.length?tg:before).slice(-1)[0]+1;}else if(imps.length)at=imps[0];else{at=lines.findIndex(l=>l.startsWith('package '))+1;lines.splice(at,0,'');at++;}lines.splice(at,0,name);}
function dropUnused(lines,outers){for(const o of outers){const re=new RegExp(String.raw`^import org\.telegram\.tgnet\.(?:tl\.)?`+o+';$');const own=lines.map((l,i)=>re.test(l)?i:-1).filter(i=>i>=0);if(own.length===1){const rest=lines.filter(l=>!/^import [\w.]+;$/.test(l)).join('\n');if(!new RegExp(String.raw`\b`+o+String.raw`\b`).test(rest))lines.splice(own[0],1);}}}
const files=cp.execSync('git ls-files "*.java" "*.kt" ":!buildSrc"',{maxBuffer:1<<28}).toString().split('\n').filter(f=>f&&fs.existsSync(f));
let changed=0,total=0;const warn=[];
for(const p of files){const text=fs.readFileSync(p,'utf8');const eol=text.includes('\r\n')?'\r\n':'\n';const outers=new Set();let count=0;
 const replace=(m,a,b)=>{const nw=names[a+'.'+b];if(nw==null)return m;count++;outers.add(a);return nw;};
 const replaceResp=(m,v,a,b)=>{if(!(names[a+'.'+b]||'').startsWith(RESP))return m;return (a+'.'+b).replace(mention,replace)+'.is('+v+')';};
 const replaceConst=(m,a,b)=>{const nw=names[a+'.'+b]||'';if(!nw.includes('.'))return m;if(nw.startsWith(RESP))return 'new TLEnumObject<>('+replace(m,a,b)+')';return (m.startsWith('instanceof')?'== ':'')+replace(m,a,b);};
 let r=text.replace(checkResp,replaceResp);r=r.replace(checkType,replaceConst).replace(create,replaceConst);r=r.replace(mention,replace);
 if(count){const lines=r.split(eol);addImport(lines,IMPORT);if(r.includes('TLEnumObject<'))addImport(lines,RIMP);dropUnused(lines,outers);if(!check)fs.writeFileSync(p,lines.join(eol));changed++;total+=count;}
 r.split(eol).forEach((line,i)=>{for(const w of line.match(/(?<![\w$.])TL_\w+\b/g)||[]){if(simple.has(w)&&!line.includes('class '+w+' '))warn.push(p+':'+(i+1)+': '+w);}});}
console.log(total+' mentions in '+changed+' files'+(check?' (not written)':''));console.log('without outer class: '+warn.length);warn.slice(0,40).forEach(w=>console.log(w));
