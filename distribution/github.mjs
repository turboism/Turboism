import { mirrorRelease,mirrorFingerprint } from './mirror.mjs';
import { REPOSITORY,CHANNELS,classify,compareVersions,parseRelease,buildReceipt } from './protocol.mjs';
export async function github(path,fetcher=fetch,token=null){
 const headers={Accept:'application/vnd.github+json','X-GitHub-Api-Version':'2022-11-28','User-Agent':'Turboism-Release-Sync'};
 // A notification's short-lived, read-only credential is used only on this fixed API origin.
 // It is never persisted, passed to mirror downloads or forwarded through redirects.
 if(token)headers.Authorization=`Bearer ${token}`;
 const response=await fetcher(`https://api.github.com/repos/${REPOSITORY}${path}`,{headers,redirect:'manual',signal:AbortSignal.timeout(15000)});
 if(!response.ok)throw new Error(`GitHub HTTP ${response.status}`);
 if(!response.headers.get('content-type')?.includes('application/json'))throw new Error('GitHub returned non-JSON');
 const length=Number(response.headers.get('content-length')??0);if(length>4*1024*1024)throw new Error('GitHub document too large');
 const reader=response.body.getReader();let size=0;const chunks=[];
 try{while(true){const {done,value}=await reader.read();if(done)break;size+=value.length;if(size>4*1024*1024){await reader.cancel();throw new Error('GitHub document too large');}chunks.push(value);}}finally{reader.releaseLock();}
 const bytes=new Uint8Array(size);let offset=0;for(const chunk of chunks){bytes.set(chunk,offset);offset+=chunk.length;}
 return {value:JSON.parse(new TextDecoder('utf-8',{fatal:true}).decode(bytes)),next:/rel="next"/.test(response.headers.get('link')??'')};
}
const OBJECT_SHA=/^[a-f0-9]{40}$/;
const ANNOTATED_TAG_BINDING=/^Turboism ([0-9A-Za-z.+-]+) \(([a-f0-9]{40})\)\r?\nCandidate payload SHA-256: ([a-f0-9]{64})(?:\r?\n)?$/;
/** Reuses a verified tag resolution only while the content-addressed tag head and receipt stay identical. */
function trustedResolution(value,head,receipt){
 if(!value||typeof value!=='object'||typeof head?.sha!=='string'||!OBJECT_SHA.test(head.sha)||value.headSha!==head.sha||value.headType!==head.type)return null;
 if(!OBJECT_SHA.test(value.sourceRevision??''))return null;
 if(receipt){
  if(!value.identity||typeof value.identity!=='object'||Array.isArray(value.identity))return null;
  if(!Object.keys(receipt).every(key=>receipt[key]===value.identity[key]))return null;
 }else if(value.identity)return null;
 return {headSha:value.headSha,headType:value.headType,sourceRevision:value.sourceRevision,identity:value.identity??null};
}
async function sourceFor(tag,fetcher,token,receipt=null,cached=null){
 const head=(await github(`/git/ref/tags/${tag}`,fetcher,token)).value.object;
 const reusable=trustedResolution(cached,head,receipt);
 if(reusable)return reusable;
 let obj=head,annotatedSource=null;
 for(let i=0;obj?.type==='tag'&&i<4;i++){
  if(!OBJECT_SHA.test(obj.sha))throw new Error('Invalid tag');
  const annotation=(await github(`/git/tags/${obj.sha}`,fetcher,token)).value;
  if(annotation?.tag!==tag||typeof annotation.message!=='string'||!annotation.object)throw new Error('Invalid annotated release tag');
  // Some previously published tags point to a promotion commit rather than
  // the immutable build source. Accept ONLY the exact source binding already
  // independently verified by the build-ledger receipt (below). Never use
  // this tag message to authorize an unsigned or unverified release.
  const binding=ANNOTATED_TAG_BINDING.exec(annotation.message);
  if(receipt&&binding){
   if(binding[1]!==receipt.version||binding[2]!==receipt.sourceRevision||tag!==`v${receipt.version}`)throw new Error('Annotated build identity mismatch');
   annotatedSource=receipt.sourceRevision;
  }
  obj=annotation.object;
 }
 if(obj?.type!=='commit'||!OBJECT_SHA.test(obj.sha))throw new Error('Invalid source commit');
 let sourceRevision=obj.sha;
 if(receipt&&obj.sha!==receipt.sourceRevision){
  if(annotatedSource!==receipt.sourceRevision)throw new Error('Unverified promoted tag source');
  sourceRevision=annotatedSource;
 }
 let identity=null;
 if(receipt){
  const result=(await github(`/contents/entries/${receipt.runId}-${receipt.runAttempt}.json?ref=build-ledger`,fetcher,token)).value;
  identity=JSON.parse(atob(result.content.replace(/\s/g,'')));
 }
 return {headSha:head.sha,headType:head.type,sourceRevision,identity};
}
function sameDownloadCounts(stored,current){
 if(!Array.isArray(stored)||stored.length!==current.length)return false;
 const counts=new Map(stored.map(asset=>[asset.name,asset.downloadCount]));
 return current.every(asset=>counts.has(asset.name)&&counts.get(asset.name)===asset.downloadCount);
}
function transientUpstream(error){
 const message=String(error?.message??error??'');
 return /^GitHub HTTP (403|408|429|5\d\d)$/.test(message)||/(?:fetch failed|network|timed? ?out|timeout|aborted)/i.test(message);
}
function previousRelease(previous,channel,activeTags){
 return (previous?.releases??[]).filter(r=>r.channel===channel&&activeTags.has(r.tag)).sort((a,b)=>compareVersions(b.version,a.version))[0]??null;
}
export const fingerprint=mirrorFingerprint;
/** Only published product releases are observed. No software builds or tags are created. */
export async function synchronize(previous,env={},fetcher=fetch,token=null){
 const raws=[];let done=false;
 for(let page=1;page<=10;page++){
  const data=await github(`/releases?per_page=100&page=${page}`,fetcher,token);if(!Array.isArray(data.value))throw new Error('Malformed release list');raws.push(...data.value);if(!data.next){done=true;break;}
 }if(!done)throw new Error('Release enumeration was incomplete');
 const grouped={stable:[],beta:[],nightly:[]},errors={};
 for(const raw of raws){try{const channel=classify(raw);if(channel&&raw.assets?.some(a=>a.name===`turboism-${raw.tag_name.slice(1)}.zip`))grouped[channel].push(raw);}catch{if(/^v\d/.test(raw.tag_name??''))errors[raw.prerelease?'beta':'stable']='INVALID_RELEASE';}}
 const known=structuredClone(previous?.known??{}),releases=[];const activeTags=new Set(Object.values(grouped).flat().map(r=>r.tag_name));
 for(const record of Object.values(known))record.active=activeTags.has(record.release.tag);
 for(const channel of CHANNELS){
  const raw=grouped[channel].sort((a,b)=>compareVersions(b.tag_name.slice(1),a.tag_name.slice(1)))[0];if(!raw)continue;
  try{
   const receipt=buildReceipt(raw.body);
   const resolution=await sourceFor(raw.tag_name,fetcher,token,receipt,known[raw.tag_name]?.verification??null);
   let release=parseRelease(raw,resolution.sourceRevision,resolution.identity);const key=release.tag;
   const stored=known[key];
   if(stored&&fingerprint(stored.release)!==fingerprint(release))throw new Error('Immutable release conflict');
   const prior=new Map((stored?.release?.assets??[]).map(a=>[a.name,a.internalBaseline]));
   release=await mirrorRelease(release,env.DOWNLOADS,fetcher);
   const assets=release.assets.map(a=>Number.isSafeInteger(prior.get(a.name))&&prior.get(a.name)>=0?{...a,internalBaseline:prior.get(a.name)}:a);
   release={...release,assets};
   // Keep countsAsOf stable while GitHub download counts are unchanged so persistence writes no row.
   const countsAsOf=stored?.active&&typeof stored.countsAsOf==='string'&&sameDownloadCounts(stored.release?.assets,assets)?stored.countsAsOf:new Date().toISOString();
   known[key]={active:true,countsAsOf,release:{tag:release.tag,sourceRevision:release.sourceRevision,assets},verification:{headSha:resolution.headSha,headType:resolution.headType,sourceRevision:resolution.sourceRevision,...(resolution.identity?{identity:resolution.identity}:{})}};releases.push(release);
  }catch(error){
   errors[channel]=String(error.message??'RELEASE_INVALID').slice(0,120);
   if(transientUpstream(error)){const cached=previousRelease(previous,channel,activeTags);if(cached)releases.push(cached);}
  }
 }
 return {schemaVersion:1,syncedAt:new Date().toISOString(),releases,known,errors};
}
