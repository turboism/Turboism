import test from 'node:test';
import assert from 'node:assert/strict';
import { existsSync } from 'node:fs';
import { DatabaseSync } from 'node:sqlite';
import { parseRelease } from '../protocol.mjs';
import { fixture } from './fixture.mjs';
import { synchronize } from '../github.mjs';
import { ReleaseRegistry } from '../worker.mjs';
const source = 'b'.repeat(40);
// Historical counts remain queryable from stored snapshots without admitting old downloads.
function historicalSnapshot(raw) {
 const version=raw.tag_name.slice(1);
 return {version,tag:raw.tag_name,assets:raw.assets.filter(a=>!a.name.endsWith('.sha256')&&!a.name.startsWith('turboism-sdk-')&&!a.name.startsWith('turboism-event-processor-')).map(a=>({name:a.name,key:`files/${a.digest.slice(7)}/${a.name}`,sha256:a.digest.slice(7),downloadCount:a.download_count}))};
}
const baseTime = Date.parse('2026-09-11T00:00:00.000Z');
async function implementation() {
  const url = new URL('../download-counts.mjs', import.meta.url);
  assert.equal(existsSync(url), true, 'Persistent download analytics must exist');
  return import(url.href);
}
function storage() {
  const db = new DatabaseSync(':memory:');
  return {db, sql: {exec(query, ...args) {return {toArray:()=>db.prepare(query).all(...args)};}},
    transactionSync(fn) {db.exec('SAVEPOINT test');try {const r=fn();db.exec('RELEASE test');return r;}catch(e){db.exec('ROLLBACK TO test');db.exec('RELEASE test');throw e;}}};
}
// Cloudflare SQL executes eagerly; emulate that property without mocking analytics behavior.
function realStorage() {
 const s=storage();s.sql.exec=(query,...args)=>{const statement=s.db.prepare(query);const rows=statement.all(...args);return{toArray:()=>rows};};return s;
}
function request(headers={}, method='GET') { return new Request('https://api.turboism.dev/files/hash/TurboismInstaller-1.2.3.exe',{method,headers:{'CF-Connecting-IP':'192.0.2.10','User-Agent':'Test browser',...headers}}); }
const response=(status=200,start=0)=>new Response(status===304?null:'bytes',{status,headers:status===206?{'Content-Range':`bytes ${start}-${start+3}/100`}:{}});
const binary={name:'TurboismInstaller-1.2.3.exe',key:'files/'+'a'.repeat(64)+'/TurboismInstaller-1.2.3.exe'};

test('GitHub analytics are nullable and do not weaken published asset validation',()=>{
 const raw=fixture();for(const a of raw.assets)a.download_count=a.name.endsWith('.sha256')?1000:10;
 const release=parseRelease(raw,source);
 assert.equal(release.assets[0].downloadCount,10);
 raw.assets[0].download_count=-1;
 assert.equal(parseRelease(raw,source).assets[0].downloadCount,null);
});
test('official starts persist; full/retry/range starts deduplicate without retaining raw IP',async()=>{
 const {DownloadCounter}=await implementation(),s=realStorage();let time=baseTime;
 const c=new DownloadCounter(s,()=>time);c.initialize();
 assert.equal(await c.record(request(),response(),binary),true);
 assert.equal(await c.record(request(),response(),binary),false);
 assert.equal(await c.record(request({Range:'bytes=0-3'}),response(206),binary),false);
 assert.equal(await c.record(request({Range:'bytes=4-7'}),response(206,4),binary),false);
 assert.equal(await c.record(request({'CF-Connecting-IP':'192.0.2.11'}),response(),binary),true);
 assert.equal(c.read([binary]).count,2);
 const restored=new DownloadCounter(s,()=>time);restored.initialize();assert.equal(restored.read([binary]).count,2);
 assert.equal(restored.read([binary]).since,new Date(baseTime).toISOString());
 assert.doesNotMatch(JSON.stringify(s.sql.exec('SELECT * FROM download_seen').toArray()),/192\.0\.2|Test browser/);
 time+=86400001;assert.equal(await restored.record(request(),response(),binary),true);assert.equal(restored.read([binary]).count,3);
});
test('repeats inside the dedup window write no rows and do not extend the window',async()=>{
 const {DownloadCounter}=await implementation(),s=realStorage();let time=baseTime;const c=new DownloadCounter(s,()=>time);c.initialize();
 const changes=()=>s.sql.exec('SELECT total_changes() AS n').toArray()[0].n;
 assert.equal(await c.record(request(),response(),binary),true);
 const afterFirst=changes();
 time+=23*3600000;assert.equal(await c.record(request(),response(),binary),false);
 assert.equal(changes(),afterFirst,'repeat hits must not write SQLite rows');
 time+=3600000;assert.equal(await c.record(request(),response(),binary),true,'window must expire from the first hit, not slide');
 assert.equal(c.read([binary]).count,2);
});
test('HEAD, sidecars, nonzero resumes, failures, validation/prefetch requests do not count',async()=>{
 const {DownloadCounter}=await implementation(),s=realStorage(),c=new DownloadCounter(s,()=>baseTime);c.initialize();
 for(const [req,res,asset] of [[request({},'HEAD'),response(),binary],[request(),response(),{...binary,name:binary.name+'.sha256'}],[request(),response(304),binary],[request(),response(503),binary],[request(),response(416),binary],[request(),response(206,5),binary],[request({'X-Turboism-Download-Purpose':'verification'}),response(),binary],[request({'Sec-Purpose':'prefetch'}),response(),binary]])assert.equal(await c.record(req,res,asset),false);
 assert.equal(c.read([binary]).count,0);
 assert.equal(c.read([binary]).since,new Date(baseTime).toISOString());
});
test('source breakdown excludes checksum downloads, retains unknowns, and is version scoped',async()=>{
 const {countsDocument,DownloadCounter}=await implementation(),s=realStorage(),c=new DownloadCounter(s,()=>baseTime);c.initialize();
 const raw=fixture();raw.assets.forEach(a=>a.download_count=a.name.endsWith('.sha256')?10000:7);const r=parseRelease(raw,source);
 const record={active:true,countsAsOf:new Date(baseTime).toISOString(),release:r};
 const d=countsDocument('1.2.3',record,c.read(r.assets));assert.equal(d.github.count,14);assert.equal(d.official.count,0);assert.equal(d.total,14);assert.equal(d.status,'ready');
 r.assets[0].downloadCount=null;const partial=countsDocument('1.2.3',record,c.read(r.assets));assert.equal(partial.total,null);assert.equal(partial.github.count,null);assert.equal(partial.status,'partial');
 assert.equal(countsDocument('1.2.3',record,null).official.count,null);
 assert.throws(()=>countsDocument('1.2.4',record,c.read(r.assets)));
});
test('refresh snapshots update analytics without treating count changes as immutable binary changes',async()=>{
 const raw=fixture();raw.assets.forEach(a=>a.download_count=10);
 const fetcher=async url=>Response.json(String(url).includes('/releases?')?[raw]:{object:{type:'commit',sha:source}});
 const first=await synchronize(null,{},fetcher);raw.assets.forEach(a=>a.download_count++);
 const next=await synchronize(first,{},fetcher);assert.equal(next.releases.length,1);
 assert.equal(next.known['v1.2.3'].release.assets[0].downloadCount,11);assert.ok(next.known['v1.2.3'].countsAsOf);
});
test('unchanged download counts keep countsAsOf so known-release rows stay unchanged',async()=>{
 const raw=fixture();raw.assets.forEach(a=>a.download_count=10);
 const fetcher=async url=>Response.json(String(url).includes('/releases?')?[raw]:{object:{type:'commit',sha:source}});
 const first=await synchronize(null,{},fetcher);first.known['v1.2.3'].countsAsOf='2020-01-01T00:00:00.000Z';
 const unchanged=await synchronize(first,{},fetcher);
 assert.equal(unchanged.known['v1.2.3'].countsAsOf,'2020-01-01T00:00:00.000Z');
 raw.assets[0].download_count=11;
 const changed=await synchronize(unchanged,{},fetcher);
 assert.notEqual(changed.known['v1.2.3'].countsAsOf,'2020-01-01T00:00:00.000Z');
});
test('registry stats read uses the actual SQLite store and analytics writes cannot interrupt files',async()=>{
 const s=realStorage(),ctx={storage:s,blockConcurrencyWhile:fn=>fn()};
 const r=parseRelease(fixture(),source),asset=r.assets[0];
 const bucket={head:async()=>({size:asset.size,checksums:{sha256:Uint8Array.from(asset.sha256.match(/../g),h=>parseInt(h,16))}}),get:async()=>({size:asset.size,body:new Uint8Array(asset.size)})};
 const registry=new ReleaseRegistry(ctx,{DOWNLOADS:bucket});await registry.ready;
 registry.snapshot={syncedAt:new Date().toISOString(),errors:{},releases:[r],known:{[r.tag]:{active:true,countsAsOf:new Date().toISOString(),release:r}}};
 const stats=await registry.fetch(new Request('https://api.turboism.dev/v1/downloads/1.2.3.json'));
 assert.equal(stats.status,200);assert.equal((await stats.json()).official.count,0);
 const missing=await registry.fetch(new Request('https://api.turboism.dev/v1/downloads/1.2.4.json'));assert.equal(missing.status,404);
 registry.counts.record=async()=>{throw new Error('storage unavailable');};
 // The exact mirror metadata requirements are exercised by the existing file-serving tests.
 const file=await registry.fetch(new Request('https://api.turboism.dev/'+asset.key,{headers:{'CF-Connecting-IP':'192.0.2.10'}}));
 assert.equal(file.status,200);assert.equal(file.headers.get('Cache-Control'),'private, no-store');
 assert.equal((await file.arrayBuffer()).byteLength,asset.size);
});
test('concurrent duplicate starts increment once and expired fingerprints are pruned',async()=>{
 const {DownloadCounter}=await implementation(),s=realStorage();let time=baseTime;const c=new DownloadCounter(s,()=>time);c.initialize();
 await Promise.all(Array.from({length:20},()=>c.record(request(),response(),binary)));
 assert.equal(c.read([binary]).count,1);assert.equal(s.sql.exec('SELECT COUNT(*) AS n FROM download_seen').toArray()[0].n,1);
 time+=86400001;c.prune();assert.equal(s.sql.exec('SELECT COUNT(*) AS n FROM download_seen').toArray()[0].n,0);assert.equal(c.read([binary]).count,1);
});
test('first mirror sync captures immutable post-pull baseline in R2 marker and subtracts internal downloads',async()=>{
 const {countsDocument,DownloadCounter}=await implementation(),s=realStorage(),c=new DownloadCounter(s,()=>baseTime);c.initialize();
 const {createHash}=await import('node:crypto');
 const hash=x=>createHash('sha256').update(x).digest('hex');
 const raw=fixture('1.4.0');
 const bytes=new Map();
 for(const a of raw.assets.filter(a=>!a.name.endsWith('.sha256'))){
  const b=Buffer.from('payload '+a.name);a.size=b.length;a.digest='sha256:'+hash(b);a.download_count=2;bytes.set(a.name,b);
 }
 for(const a of raw.assets.filter(a=>a.name.endsWith('.sha256'))){
  const name=a.name.slice(0,-7),b=Buffer.from(hash(bytes.get(name))+'  '+name+'\n');a.size=b.length;a.digest='sha256:'+hash(b);a.download_count=9;bytes.set(a.name,b);
 }
 const store=new Map();
 const meta=(key,x)=>({key,size:x.bytes.length,etag:'stored-'+hash(x.bytes),checksums:{sha256:Uint8Array.from(Buffer.from(hash(x.bytes),'hex')).buffer}});
 const bucket={
  async head(key){const x=store.get(key);return x?meta(key,x):null;},
  async get(key){const x=store.get(key);return x?{...meta(key,x),body:new Response(x.bytes).body,json:async()=>JSON.parse(x.bytes),text:async()=>x.bytes.toString()}:null;},
  async put(key,body,options={}){assert.equal(options.onlyIf?.etagDoesNotMatch,'*');if(store.has(key))return null;const b=Buffer.from(await new Response(body).arrayBuffer());store.set(key,{bytes:b});return meta(key,{bytes:b});}
 };
 const fetcher=async url=>{
  const u=new URL(url);
  if(u.hostname==='api.github.com')return Response.json(u.pathname.endsWith('/releases')?[raw]:{object:{type:'commit',sha:source}});
  const b=bytes.get(u.pathname.split('/').at(-1));
  return new Response(b,{headers:{'Content-Length':String(b.length),'Content-Type':'application/octet-stream'}});
 };
 const first=await synchronize(null,{DOWNLOADS:bucket},fetcher);
 const marker=JSON.parse(store.get('mirrors/v1.4.0.json').bytes.toString());
 assert.deepEqual(marker.baseline,{
  'TurboismInstaller-1.4.0.exe':3,
  'turboism-1.4.0.zip':3,
 });
 const initialCounts=countsDocument('1.4.0',first.known['v1.4.0'],c.read(first.releases[0].assets));
 assert.equal(initialCounts.github.internalBaseline,6);
 assert.equal(initialCounts.github.count,0);
 assert.equal(initialCounts.total,0);
 assert.deepEqual(initialCounts.assets.map(a=>a.github),[0,0]);
 assert.deepEqual(initialCounts.assets.map(a=>a.internalBaseline),[3,3]);

 // Next sync: GitHub reflects the mirror pull (+1 -> 3) plus 5 public downloads on exe (-> 8).
 for(const a of raw.assets.filter(a=>!a.name.endsWith('.sha256')))a.download_count=a.name.endsWith('.exe')?8:3;
 const second=await synchronize(first,{DOWNLOADS:bucket},fetcher);
 const updatedCounts=countsDocument('1.4.0',second.known['v1.4.0'],c.read(second.releases[0].assets));
 assert.equal(updatedCounts.github.internalBaseline,6);
 assert.equal(updatedCounts.github.count,5);
 assert.equal(updatedCounts.total,5);
 assert.deepEqual(updatedCounts.assets.map(a=>a.github),[5,0]);
});
test('reviewed baseline overrides subtract pre-baseline internal downloads and clamp never-negative',async()=>{
 const {countsDocument,DownloadCounter}=await implementation(),s=realStorage(),c=new DownloadCounter(s,()=>baseTime);c.initialize();
 const betaRaw=fixture('0.67.0-beta.1',true,true,true);
 const observed={'TurboismInstaller-0.67.0-beta.1.exe':3,'TurboismInstaller-0.67.0-beta.1.jar':3,'turboism-0.67.0-beta.1-full.zip':3,'turboism-0.67.0-beta.1-lite.zip':2};
 for(const a of betaRaw.assets)a.download_count=observed[a.name]??2;
 const betaRelease=historicalSnapshot(betaRaw);
 const betaRecord={active:true,countsAsOf:new Date(baseTime).toISOString(),release:betaRelease};
 const betaCounts=countsDocument('0.67.0-beta.1',betaRecord,c.read(betaRelease.assets));
 assert.equal(betaCounts.status,'ready');
 assert.equal(betaCounts.github.internalBaseline,8);
 assert.equal(betaCounts.github.count,3);
 assert.equal(betaCounts.official.count,0);
 assert.equal(betaCounts.total,3);
 assert.deepEqual(betaCounts.assets.map(a=>a.internalBaseline),[2,2,2,2]);
 assert.deepEqual(betaCounts.assets.map(a=>a.github),[1,1,1,0]);
 assert.deepEqual(betaCounts.assets.map(a=>a.total),[1,1,1,0]);

 // Never-negative when upstream count is lower than baseline (e.g. lagging GitHub cache = 0).
 for(const a of betaRelease.assets)a.downloadCount=0;
 const clamped=countsDocument('0.67.0-beta.1',betaRecord,c.read(betaRelease.assets));
 assert.equal(clamped.github.internalBaseline,8);
 assert.equal(clamped.github.count,0);
 assert.deepEqual(clamped.assets.map(a=>a.github),[0,0,0,0]);

 // Historical release v0.44.0 uses derived mirror baseline = 1 per binary (4 total).
 const v044Raw=fixture('0.44.0',false,false,true);
 const v044Observed={'TurboismInstaller-0.44.0.exe':3,'TurboismInstaller-0.44.0.jar':2,'turboism-0.44.0-full.zip':12,'turboism-0.44.0-lite.zip':3};
 for(const a of v044Raw.assets)a.download_count=v044Observed[a.name]??2;
 const v044Release=historicalSnapshot(v044Raw);
 const v044Counts=countsDocument('0.44.0',{active:true,countsAsOf:new Date(baseTime).toISOString(),release:v044Release},c.read(v044Release.assets));
 assert.equal(v044Counts.github.internalBaseline,4);
 assert.equal(v044Counts.github.count,16);
 assert.deepEqual(v044Counts.assets.map(a=>a.github),[2,1,11,2]);
});
test('missing baseline defaults to zero without fabricating counts for null upstream data',async()=>{
 const {countsDocument,DownloadCounter,baselineFor}=await implementation(),s=realStorage(),c=new DownloadCounter(s,()=>baseTime);c.initialize();
 const raw=fixture('9.9.9');raw.assets.filter(a=>!a.name.endsWith('.sha256')).forEach((a,i)=>a.download_count=i+1);
 const release=parseRelease(raw,source);
 assert.equal(baselineFor('v9.9.9',release.assets[0]),0);
 const d=countsDocument('9.9.9',{active:true,countsAsOf:new Date(baseTime).toISOString(),release},c.read(release.assets));
 assert.equal(d.github.internalBaseline,0);
 assert.deepEqual(d.assets.map(a=>a.internalBaseline),[0,0]);
 assert.deepEqual(d.assets.map(a=>a.github),[1,2]);
 assert.equal(d.github.count,3);

 release.assets[0].downloadCount=null;
 const partial=countsDocument('9.9.9',{active:true,countsAsOf:new Date(baseTime).toISOString(),release},c.read(release.assets));
 assert.equal(partial.status,'partial');
 assert.equal(partial.github.count,null);
 assert.equal(partial.github.internalBaseline,0);
 assert.equal(partial.assets[0].github,null);
});
