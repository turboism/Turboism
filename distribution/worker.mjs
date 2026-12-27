import { DownloadCounter,countsDocument } from './download-counts.mjs';
import { CHANNELS,ORIGIN,SNAPSHOT_REFRESH_MS,documentFor,jsonResponse,snapshotAge,snapshotUsable } from './protocol.mjs';
import { synchronize } from './github.mjs';
import { serveFile } from './files.mjs';
import { START_RE,beginEdgeDownload } from './edge-redirect.mjs';
import {PLUGIN_API_RE,handlePluginJarGateway} from './plugin-jars.mjs';
import { verifyGitHubIdentity } from './identity.mjs';
import { FrameworkAuthority,RESOURCE_RE,forwardPublisher,serveFramework,withIncremental } from './framework.mjs';
import { handleChangelogRequest } from './changelog.mjs';
const registry=env=>env.REGISTRY.get(env.REGISTRY.idFromName('turboism'));
// Bound fallback attempts, including reads authenticated by a configured secret.
const INITIAL_RETRY_MS=10*60*1000;
const REGISTRY_R2_STATE_KEY='state/release-registry.json';
const VALID_PUBLISHER_WORKFLOW_RE=/^[A-Za-z0-9._-]+\.yml$/;
const SYNC_NOTIFIER_WORKFLOW='notify-release-api.yml';
const NIGHTLY_CHANNELS=['nightly'];
function isAllowedPublisherWorkflow(value){return VALID_PUBLISHER_WORKFLOW_RE.test(value??'')&&value!==SYNC_NOTIFIER_WORKFLOW;}
function isQuotaError(error){return /rows written|Durable Objects free tier|no such table/i.test(String(error?.message??error??''));}
async function syncCredential(request){
 if(!request.body)return null; // Existing OIDC-only notifications remain valid.
 if(request.headers.get('Content-Type')!=='application/json')throw new Error('Invalid sync credential');
 const reader=request.body.getReader(),bytes=new Uint8Array(16384);let size=0;
 try{while(true){const {done,value}=await reader.read();if(done)break;if(size+value.length>bytes.length){await reader.cancel();throw new Error('Invalid sync credential');}bytes.set(value,size);size+=value.length;}}finally{reader.releaseLock();}
 const body=JSON.parse(new TextDecoder('utf-8',{fatal:true}).decode(bytes.subarray(0,size)));
 if(!body||Array.isArray(body)||Object.keys(body).length!==1||typeof body.githubToken!=='string'||body.githubToken.length>8192||!/^[\x21-\x7e]+$/.test(body.githubToken))throw new Error('Invalid sync credential');
 return body.githubToken;
}
export default {
 async fetch(request,env){
  const url=new URL(request.url),path=url.pathname;
  if(path==='/v1/sync'&&request.method==='POST'){
   try{await verifyGitHubIdentity(request.headers.get('Authorization')?.replace(/^Bearer /,''));}catch{return jsonResponse(request,{error:{code:'UNAUTHORIZED'}},401);}
   let token;try{token=await syncCredential(request);}catch{return jsonResponse(request,{error:{code:'INVALID_SYNC_CREDENTIAL'}},400);}
   // Keep the upstream credential out of request URLs and headers captured by request telemetry.
   return registry(env).fetch(new Request('https://registry.internal/_refresh',{method:'POST',...(token?{headers:{'Content-Type':'application/json'},body:JSON.stringify({githubToken:token})}:{})}));
  }
  if((path==='/v1/framework/admit'||path==='/v1/framework/withdraw')&&request.method==='POST'){
   // Dedicated protected workflows (and optional environments), never the sync notifier.
   const primaryWorkflow=env.FRAMEWORK_PUBLISHER_WORKFLOW;
   const nightlyWorkflow=env.FRAMEWORK_NIGHTLY_PUBLISHER_WORKFLOW;
   const primaryConfigured=Boolean(primaryWorkflow);
   const nightlyConfigured=Boolean(nightlyWorkflow);
   if((!primaryConfigured&&!nightlyConfigured)||(primaryConfigured&&!isAllowedPublisherWorkflow(primaryWorkflow))||(nightlyConfigured&&!isAllowedPublisherWorkflow(nightlyWorkflow)))return jsonResponse(request,{error:{code:'FRAMEWORK_DISABLED'}},503);
   const token=request.headers.get('Authorization')?.replace(/^Bearer /,'');
   let allowedChannels=null;
   if(primaryConfigured){
    try{await verifyGitHubIdentity(token,fetch,{workflow:primaryWorkflow,environment:env.FRAMEWORK_PUBLISHER_ENVIRONMENT||null});allowedChannels=CHANNELS;}catch{}
   }
   if(!allowedChannels&&nightlyConfigured){
    const nightlyEnvironment=env.FRAMEWORK_NIGHTLY_PUBLISHER_ENVIRONMENT??env.FRAMEWORK_PUBLISHER_ENVIRONMENT??null;
    try{await verifyGitHubIdentity(token,fetch,{workflow:nightlyWorkflow,environment:nightlyEnvironment||null,allowSchedule:true});allowedChannels=NIGHTLY_CHANNELS;}catch{}
   }
   if(!allowedChannels)return jsonResponse(request,{error:{code:'UNAUTHORIZED'}},401);
   return forwardPublisher(request,env,path.slice('/v1/framework/'.length),allowedChannels);
  }
  if(request.method==='OPTIONS')return new Response(null,{status:204,headers:{'Access-Control-Allow-Origin':'*','Access-Control-Allow-Methods':'GET, HEAD, OPTIONS','Access-Control-Allow-Headers':'If-None-Match, Range, If-Range','Access-Control-Max-Age':'600'}});
  if(!['GET','HEAD'].includes(request.method))return jsonResponse(request,{error:{code:'METHOD_NOT_ALLOWED'}},405);
  if(path==='/')return jsonResponse(request,{service:'Turboism release API',schemaVersion:1,channels:CHANNELS.map(c=>`${ORIGIN}/v1/releases/${c}.json`),changelog:`${ORIGIN}/v1/changelog`,source:'https://github.com/turboism/Turboism/releases'});
  if(path==='/v1/changelog'||path==='/v1/changelog.json')return handleChangelogRequest(request);
  if(PLUGIN_API_RE.test(path))return handlePluginJarGateway(request,env);
  if(RESOURCE_RE.test(path))return serveFramework(request,env);
  if(START_RE.test(path)||/^\/v1\/downloads\/[0-9A-Za-z.-]{1,96}\.json$/.test(path)||path==='/health'||/^\/v1\/releases\/(stable|beta|nightly)\.json$/.test(path)||/^\/files\/[a-f0-9]{64}\/[A-Za-z0-9][A-Za-z0-9._-]*$/.test(path))return registry(env).fetch(request);
  return jsonResponse(request,{error:{code:'NOT_FOUND'}},404);
 },
 // Anonymous fallback refreshes stale data, without disturbing a recent authenticated notification.
 async scheduled(_event,env,ctx){ctx.waitUntil(registry(env).fetch(new Request('https://registry.internal/health')).catch(error=>console.error('Scheduled release refresh failed:',error?.message??error)));},
};
/** A single durable registry serializes snapshots, persists known hashes, and coalesces refreshes. */
export { FrameworkAuthority };
export class ReleaseRegistry {
 constructor(ctx,env){
  this.ctx=ctx;this.env=env;this.snapshot=null;this.refreshing=null;this.refreshAuthenticated=false;this.retryAt=0;this.retryDelay=INITIAL_RETRY_MS;this.persistedKnown=new Map();
  this.ready=ctx.blockConcurrencyWhile(async()=>{
   const sql=ctx.storage.sql;
   // Probe existing tables with reads first; DDL must not block startup when the daily row-write quota is exhausted.
   const ensureTable=(name,statement)=>{
    let exists=false;try{sql.exec(`SELECT 1 FROM ${name} LIMIT 1`).toArray();exists=true;}catch{}
    if(!exists)try{sql.exec(statement);}catch(error){console.error('Release registry schema initialization failed:',error?.message??error);}
   };
   ensureTable('metadata','CREATE TABLE IF NOT EXISTS metadata (id INTEGER PRIMARY KEY, value TEXT NOT NULL)');
   ensureTable('known_releases','CREATE TABLE IF NOT EXISTS known_releases (tag TEXT PRIMARY KEY, value TEXT NOT NULL)');
   this.counts=new DownloadCounter(ctx.storage);
   try{this.counts.initialize();}catch{console.error('Download analytics initialization failed');}
   try{
    const row=sql.exec('SELECT value FROM metadata WHERE id=1').toArray()[0];
    if(row){
     this.snapshot=JSON.parse(row.value);this.snapshot.known={};
     for(const stored of sql.exec('SELECT tag,value FROM known_releases').toArray()){
      this.snapshot.known[stored.tag]=JSON.parse(stored.value);this.persistedKnown.set(stored.tag,stored.value);
     }
    }
   }catch(error){console.error('Release registry state load failed:',error?.message??error);}
   try{
    const fallback=await this.loadR2Snapshot();
    if(fallback&&(!this.snapshot||Date.parse(fallback.syncedAt??'')>Date.parse(this.snapshot.syncedAt??'')))this.snapshot=fallback;
   }catch(error){console.error('Release registry R2 state load failed:',error?.message??error);}
  });
 }
 async loadR2Snapshot(){
  if(!this.env?.DOWNLOADS)return null;
  const object=await this.env.DOWNLOADS.get(REGISTRY_R2_STATE_KEY);
  if(!object)return null;
  const parsed=JSON.parse(new TextDecoder().decode(await object.arrayBuffer()));
  return parsed&&typeof parsed==='object'&&typeof parsed.syncedAt==='string'?parsed:null;
 }
 async persistSnapshot(){
  try{this.save();return;}catch(error){if(!isQuotaError(error))console.error('Release snapshot persistence failed:',error?.message??error);}
  try{
   if(!this.env?.DOWNLOADS)return;
   const {known,...metadata}=this.snapshot;
   await this.env.DOWNLOADS.put(REGISTRY_R2_STATE_KEY,JSON.stringify({...metadata,known}));
  }catch(error){console.error('Release snapshot R2 persistence failed:',error?.message??error);}
 }
 save(){
  const {known,...metadata}=this.snapshot;
  const changed=[];
  for(const [tag,value] of Object.entries(known??{})){
   const serialized=JSON.stringify(value);
   if(this.persistedKnown.get(tag)!==serialized)changed.push([tag,serialized]);
  }
  this.ctx.storage.transactionSync(()=>{
   this.ctx.storage.sql.exec('INSERT OR REPLACE INTO metadata (id,value) VALUES (1,?)',JSON.stringify(metadata));
   for(const [tag,serialized] of changed)this.ctx.storage.sql.exec('INSERT OR REPLACE INTO known_releases (tag,value) VALUES (?,?)',tag,serialized);
  });
  for(const [tag,serialized] of changed)this.persistedKnown.set(tag,serialized);
 }
 async refresh(token=null){
  const credential=token||this.env?.GITHUB_SYNC_TOKEN||null;
  while(this.refreshing){
   const authenticated=this.refreshAuthenticated;
   await this.refreshing;
   if(!token||authenticated)return;
  }
  // Only an explicit trusted notification with its own token bypasses backoff.
  if(!token&&Date.now()<this.retryAt)return;
  this.refreshAuthenticated=Boolean(token);
  this.refreshing=(async()=>{
   try{this.counts?.prune();}catch{console.error('Download analytics cleanup failed');}
   const previous=this.snapshot;
   let next;
   try{next=await synchronize(previous,this.env,fetch,credential);}
   catch(error){
    if(previous?.syncedAt&&Array.isArray(previous.releases)&&previous.releases.length){this.snapshot={...previous,refreshError:'SYNC_UNAVAILABLE'};delete this.snapshot.error;}
    else this.snapshot={...(previous??{}),error:'SYNC_UNAVAILABLE',refreshError:'SYNC_UNAVAILABLE'};
    // In-memory only: an upstream failure must not spend SQLite or R2 writes.
    this.retryAt=Date.now()+this.retryDelay;
    this.retryDelay=Math.min(2*this.retryDelay,SNAPSHOT_REFRESH_MS);
    console.error('Release refresh failed:',error?.message??error);
    return;
   }
   this.retryAt=0;this.retryDelay=INITIAL_RETRY_MS;
   this.snapshot={...next,refreshError:null};
   await this.persistSnapshot();
  })().finally(()=>{this.refreshing=null;});return this.refreshing;
 }
 async fetch(request){
  await this.ready;const path=new URL(request.url).pathname;
  if(path==='/_refresh'||!this.snapshot||this.snapshot.error||snapshotAge(this.snapshot)>SNAPSHOT_REFRESH_MS)await this.refresh(path==='/_refresh'?await syncCredential(request):null);
  if(path==='/_refresh'||path==='/health'){
   const usable=snapshotUsable(this.snapshot),fresh=usable&&snapshotAge(this.snapshot)<=SNAPSHOT_REFRESH_MS&&!this.snapshot?.refreshError&&!Object.keys(this.snapshot?.errors??{}).length;
   return jsonResponse(request,{service:'turboism-release-api',status:fresh?'ready':usable?'degraded':'unavailable',synchronizedAt:this.snapshot?.syncedAt??null,mirrorConfigured:Boolean(this.env.DOWNLOADS),channels:CHANNELS.map(channel=>({channel,status:documentFor(this.snapshot,channel).status,...(this.snapshot?.errors?.[channel]?{syncError:this.snapshot.errors[channel]}:{})}))},usable?200:503);
  }
  if(START_RE.test(path))return beginEdgeDownload(request,this.env,this.snapshot,this.counts);
  const stats=/^\/v1\/downloads\/([0-9A-Za-z.-]{1,96})\.json$/.exec(path);
  if(stats){
   const record=this.snapshot?.known?.['v'+stats[1]];
   if(!snapshotUsable(this.snapshot))return jsonResponse(request,{status:'unavailable',error:{code:'STATS_UNAVAILABLE'}},503);
   if(!record?.active)return jsonResponse(request,{status:'unavailable',error:{code:'RELEASE_UNKNOWN_OR_WITHDRAWN'}},404);
   let official=null;try{official=this.counts.read(record.release.assets);}catch{console.error('Download analytics read failed');}
   const response=await jsonResponse(request,countsDocument(stats[1],record,official));
   // Counts change on file requests, independently of the cached release snapshot.
   response.headers.set('Cache-Control','private, no-store');
   return response;
  }
  const match=/^\/v1\/releases\/(stable|beta|nightly)\.json$/.exec(path);
  if(match){const value=await withIncremental(documentFor(this.snapshot,match[1]),this.env);return jsonResponse(request,value,value.status==='unavailable'?503:200);}
  if(path.startsWith('/files/')){
   if(!snapshotUsable(this.snapshot))return jsonResponse(request,{error:{code:'SYNC_UNAVAILABLE'}},503);
   const key=path.slice(1);
   for(const value of Object.values(this.snapshot.known??{}))if(value.active){
    const a=value.release.assets.flatMap(x=>[x,x.checksum]).find(x=>x.key===key);if(a){
     const response=await serveFile(request,this.env.DOWNLOADS,a);
     try{await this.counts.record(request,response,a);}catch{console.error('Download analytics write failed');}
     return response;
    }
   }
   return jsonResponse(request,{error:{code:'RELEASE_WITHDRAWN_OR_UNKNOWN'}},410);
  }
  return jsonResponse(request,{error:{code:'NOT_FOUND'}},404);
 }
}
