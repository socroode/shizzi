package datapath

import (
	"fmt"
	"io"
	"net"
	"net/http"
	"strings"
)

// serveAdminWeb exposes an independent, local browser client for the existing
// Admin API. The customer's custom captive portal is never rewritten.
// No credential form is delivered over HTTP, even on legacy configurations.
func serveAdminWeb(conn net.Conn, request *http.Request) bool {
	if request.URL.Path != "/admin" && request.URL.Path != "/admin/" {
		return false
	}
	if request.Host != portalIP && request.Host != portalIP+":443" && request.Host != portalIP+":80" {
		// Preserve the captive portal's behavior for unrelated external hosts.
		return false
	}
	if request.Method != http.MethodGet && request.Method != http.MethodHead {
		_, _ = io.WriteString(conn, "HTTP/1.1 405 Method Not Allowed\r\nAllow: GET, HEAD\r\nCache-Control: no-store\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
		return true
	}
	if request.TLS == nil {
		_, _ = io.WriteString(conn, "HTTP/1.1 302 Found\r\nLocation: https://192.0.2.1/admin\r\nCache-Control: no-store\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
		return true
	}
	nonce := randomHex(24)
	body := strings.ReplaceAll(adminWebHTML, "__SHIZZI_NONCE__", nonce)
	_, _ = fmt.Fprintf(conn, "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\nX-Frame-Options: DENY\r\nContent-Security-Policy: default-src 'none'; script-src 'nonce-%s'; style-src 'nonce-%s'; connect-src 'self'; form-action 'none'; base-uri 'none'; frame-ancestors 'none'\r\nContent-Length: %d\r\nConnection: close\r\n\r\n", nonce, nonce, len(body))
	if request.Method == http.MethodGet {
		_, _ = io.WriteString(conn, body)
	}
	return true
}

const adminWebHTML = `<!doctype html>
<html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Shizzi Admin Web</title>
<style nonce="__SHIZZI_NONCE__">
:root{color-scheme:light dark;font-family:system-ui,sans-serif}body{max-width:52rem;margin:2rem auto;padding:0 1rem}form,section{border:1px solid #8886;border-radius:12px;padding:1rem;margin:1rem 0}label,input,button{display:block;font:inherit}input{box-sizing:border-box;width:100%;padding:.7rem;margin:.4rem 0 1rem}button{padding:.6rem 1rem;margin:.5rem 0;cursor:pointer}button:disabled{opacity:.5}li{padding:.3rem 0;overflow-wrap:anywhere}#message{overflow-wrap:anywhere}small{opacity:.8}
[hidden]{display:none!important}details{padding:.65rem;border-bottom:1px solid #8886}summary{font-weight:600;cursor:pointer}textarea,select{width:100%;box-sizing:border-box;padding:.6rem;font:inherit}pre{white-space:pre-wrap;overflow-wrap:anywhere}#message{position:sticky;top:0;background:Canvas;z-index:1;padding:.5rem}button{display:inline-block;margin:.3rem;border-radius:.5rem;border:1px solid #8889}
</style></head><body>
<h1>Shizzi Admin Web</h1><small>Administration locale · 0.4.3.5.10.10.01 · Vérifiez le certificat avec le code de sécurité affiché sur le routeur.</small>
<p id="message" role="status" aria-live="polite"></p>
<form id="login" autocomplete="off">
<label for="username">Identifiant administrateur</label><input id="username" required autocomplete="username">
<label for="password">Mot de passe existant</label><input id="password" type="password" required autocomplete="current-password">
<button id="signin" type="submit">Connexion</button>
</form>
<section id="dashboard" hidden>
<h2 id="router">Routeur</h2>
<button id="refresh" type="button">Actualiser</button><button id="logout" type="button">Déconnexion</button>
<div id="controls"></div><h3>Résumé</h3><ul id="summary"></ul><h3>Comptes</h3><ul id="accounts"></ul>
<form id="accountCreate"><h4>Créer un compte</h4><label for="newNumber">Numéro</label><input id="newNumber" required><label for="newName">Nom</label><input id="newName" required><label for="newPin">PIN / mot de passe</label><input id="newPin" type="password" required autocomplete="new-password"><button type="submit">Créer</button></form>
<form id="accountEdit"><h4>Modifier un compte</h4><label for="editNumber">Compte</label><select id="editNumber" required></select><label for="editName">Nouveau nom (facultatif)</label><input id="editName"><button id="rename" type="button">Renommer</button><label for="editPin">Nouveau PIN</label><input id="editPin" type="password" autocomplete="new-password"><button id="pin" type="button">Changer le PIN</button></form>
<h3>Offres Internet</h3><ul id="offers"></ul><h3>Vouchers Internet</h3><ul id="vouchers"></ul><h3>Offres média</h3><ul id="mediaOffers"></ul><h3>Vouchers média</h3><ul id="mediaVouchers"></ul>
<form id="credentials"><h4>Changer les identifiants Admin</h4><label for="adminUsername">Nouvel identifiant</label><input id="adminUsername" required><label for="adminPassword">Nouveau mot de passe (8 caractères minimum)</label><input id="adminPassword" type="password" required minlength="8" autocomplete="new-password"><button type="submit">Changer les identifiants</button></form>
</section>
<noscript>JavaScript est nécessaire. Aucun identifiant ne doit être saisi sans JavaScript.</noscript>
<script src="/portal-crypto.js" nonce="__SHIZZI_NONCE__"></script>
<script nonce="__SHIZZI_NONCE__">
'use strict';
(function(){
const byId=id=>document.getElementById(id);
const enc=new TextEncoder();
const hex=b=>Array.from(new Uint8Array(b),n=>n.toString(16).padStart(2,'0')).join('');
let token='',busy=false,lastInteraction=Date.now();
for(const event of ['pointerdown','keydown','input'])window.addEventListener(event,()=>{lastInteraction=Date.now();});
setInterval(()=>{
 if(!token||busy)return;
 if(Date.now()-lastInteraction>=29*60000){signout().catch(()=>{});return;}
 if(document.hidden||document.querySelector('details[open]')||document.activeElement?.matches('input,select,textarea')||
    Array.from(document.querySelectorAll('#dashboard input')).some(el=>el.closest('form')&&!el.closest('details')&&el.id!=='adminUsername'&&el.value))return;
 if(Date.now()-lastInteraction>120000)return;
 setBusy(true);refresh().catch(e=>report(e.message)).finally(()=>setBusy(false));
},30000);
const report=s=>{byId('message').textContent=s;};
function setBusy(v){busy=v;for(const b of document.querySelectorAll('button'))b.disabled=v;}
function clearSession(){token='';byId('dashboard').hidden=true;byId('login').hidden=false;for(const id of ['controls','summary','accounts','editNumber','offers','vouchers','mediaOffers','mediaVouchers'])byId(id).replaceChildren();byId('router').textContent='Routeur';for(const form of ['accountCreate','accountEdit','credentials'])byId(form).reset();byId('password').value='';}
async function api(path,options={},authenticated=false){
  const headers=new Headers(options.headers||{});
  headers.set('Accept','application/json');
  if(authenticated){if(!token)throw new Error('Session absente.');headers.set('X-Shizzi-Admin-Token',token);}
  const r=await fetch('/api/v1/admin'+path,{...options,headers,cache:'no-store',redirect:'error',credentials:'omit',mode:'same-origin'});
  if(authenticated&&r.status===401){clearSession();throw new Error('Session expirée. Reconnectez-vous.');}
  const j=await r.json();
  if(!r.ok||!j.ok)throw new Error(j.message||('Erreur HTTP '+r.status));
  return j;
}
async function proof(salt,password,nonce,iterations){
  let hash=hex(await crypto.subtle.digest('SHA-256',enc.encode(salt+':'+password)));
  if(iterations===120000){
    const key=await crypto.subtle.importKey('raw',enc.encode(hash),'PBKDF2',false,['deriveBits']);
    hash=hex(await crypto.subtle.deriveBits({name:'PBKDF2',hash:'SHA-256',salt:enc.encode(salt),iterations},key,256));
  }else if(iterations!==0)throw new Error('Méthode d’authentification non prise en charge.');
  const key=await crypto.subtle.importKey('raw',enc.encode(hash),{name:'HMAC',hash:'SHA-256'},false,['sign']);
  return hex(await crypto.subtle.sign('HMAC',key,enc.encode(nonce)));
}
function line(list,label){const li=document.createElement('li');li.textContent=label;list.append(li);return li;}
function button(parent,label,fn){const b=document.createElement('button');b.type='button';b.textContent=label;b.disabled=busy;b.addEventListener('click',fn);parent.append(b);}
async function command(action,params){
 const accepted=await api('/command',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({action,params})},true);
 if(!accepted.id)throw new Error('Commande non confirmée. Actualisez avant de réessayer.');
 for(let i=0;i<20;i++){
  await new Promise(resolve=>setTimeout(resolve,500));
  const result=await api('/result?id='+encodeURIComponent(accepted.id),{},true);
  if(!result.pending){if(!result.success)throw new Error(result.message||'Commande refusée.');return result;}
 }
 throw new Error('Résultat non confirmé. Actualisez avant toute nouvelle commande.');
}
async function execute(action,params){
 if(busy||!token)return;
 setBusy(true);
 try{const result=await command(action,params);await refresh();report(result.message||'Commande confirmée.');}
 catch(e){report(action==='admin.credentials'&&!token?'Session fermée. Vérifiez les nouveaux identifiants en vous reconnectant.':e.message||'Résultat non confirmé. Actualisez avant de réessayer.');}
 finally{setBusy(false);}
}
function panel(parent,title){
 const el=document.createElement('details'),s=document.createElement('summary');
 s.textContent=title;el.append(s);parent.append(el);return el;
}
function editor(parent,action,fields,initial={},fixed={},caption='Enregistrer',warning=''){
 const f=document.createElement('form'),inputs=[];
 for(const [key,label,type='text',min=0] of fields){
  const l=document.createElement('label');l.textContent=label;
  const el=document.createElement(Array.isArray(type)?'select':type==='area'?'textarea':'input');
  if(Array.isArray(type))for(const item of type)el.add(new Option(item[1],item[0]));
  else if(type==='area'){el.rows=8;el.maxLength=100000;}
  else el.type=type;
  const unit={downloadBps:1000000,uploadBps:1000000,quotaBytes:1000000000}[key]||1;
  if(type==='number'){el.step=String(1/unit);el.min=min;el.max=['durationDays','priceXpf'].includes(key)?2147483647:Number.MAX_SAFE_INTEGER;}
  el.required=!['html','message','allowedAccounts'].includes(key);
  if(key==='price'||key==='amount')el.inputMode='decimal';
  if(key==='count')el.max=100;
  el.autocomplete='off';
  if(initial[key]!=null)el.value=unit===1?initial[key]:initial[key]/unit;
  inputs.push([key,el,unit]);l.append(el);f.append(l);
 }
 const submit=document.createElement('button');submit.textContent=caption;submit.disabled=busy;f.append(submit);
 f.onsubmit=e=>{
  e.preventDefault();if(busy||!token)return;
  const data={...fixed};
  for(const [key,el,unit] of inputs){
   const v=el.value;
   data[key]=el.type==='number'?Math.round(el.valueAsNumber*unit):key==='allowedAccounts'?v.split(/[,\s]+/).filter(Boolean):key==='html'&&v===initial.html?.replace(/\r\n?/g,'\n')?initial.html:v;
   if(el.type==='password')el.value='';
  }
  if(action==='offer.upsert'){
   if(data.kind!=='DATA')data.quotaBytes=0;
   if(data.kind==='DATA_EXTENSION')data.downloadBps=data.uploadBps=0;
   if(data.kind==='DATA'&&!data.quotaBytes){report('Saisissez un volume DATA positif.');return;}
   if(![data.downloadBps,data.uploadBps,data.quotaBytes].every(Number.isSafeInteger)){report('Valeur hors limites.');return;}
  }
  if(warning&&!confirm(warning))return;
  execute(action,data);
 };
 parent.append(f);
}
function denomination(c){return c.code+':'+c.decimals;}
function showPrice(plan,state){
 const price=String(plan.price??plan.priceXpf??'0').replace('.',',');
 return price+' '+(state.credit?.symbol||'F')+(/^0+(,0+)?$/.test(price)?' · code seul':'');
}
function creditTools(parent,c){
 if(!c)return;
 const root=panel(parent,'Crédit prépayé · '+c.code+(c.enabled?' · actif':' · inactif'));
 const info=document.createElement('p');
 info.textContent='Une devise pour tous les comptes. Pour vendre une offre, indiquez un prix positif. À zéro, elle reste accessible par code dédié.';
 root.append(info);
 const f=document.createElement('form');
 root.append(f);
 function field(label,el){
  const l=document.createElement('label');l.textContent=label;l.append(el);f.append(l);return el;
 }
 function input(label,value){
  const el=field(label,document.createElement('input'));el.value=value;el.required=true;return el;
 }
 const on=field('Achats par crédit',document.createElement('select'));
 on.add(new Option('Désactivés','0'));on.add(new Option('Activés','1'));on.value=c.enabled?'1':'0';
 const presets={XPF:'F',XOF:'F CFA',EUR:'€',USD:'US$',CNY:'¥'};
 const selector=field('Devise du routeur',document.createElement('select'));
 for(const [key,sign] of Object.entries(presets))selector.add(new Option(key+' · '+sign,key));
 selector.add(new Option('Autre devise',''));
 selector.value=Object.prototype.hasOwnProperty.call(presets,c.code)?c.code:'';
 const code=input('Code personnalisé',c.code),symbol=input('Symbole',c.symbol),dec=input('Décimales de 0 à 6',c.decimals);
 code.maxLength=8;symbol.maxLength=12;dec.type='number';dec.min=0;dec.max=6;
 function custom(){code.parentElement.hidden=!!selector.value;code.disabled=!!selector.value;}
 custom();
 selector.onchange=()=>{
  code.value=selector.value;symbol.value=presets[selector.value]||'';dec.value=2;custom();
 };
 const save=document.createElement('button');save.textContent='Enregistrer les paramètres de crédit';f.append(save);
 f.onsubmit=e=>{
  e.preventDefault();
  const next={unit:denomination(c),enabled:on.value==='1',code:(selector.value||code.value).trim().toUpperCase(),symbol:symbol.value.trim(),decimals:dec.valueAsNumber};
  next.resetPrices=denomination(next)!==next.unit;
  if(next.resetPrices&&!confirm('Tous les prix Internet et Media seront remis à zéro. Les codes dédiés seront conservés. Continuer ?'))return;
  execute('credit.configure',next);
 };
 if(c.enabled)editor(root,'credit.generate',[
  ['amount','Montant du coupon ('+c.code+')'],['count','Nombre de coupons (1 à 100)','number',1]
 ],{count:1},{unit:denomination(c)},'Générer les coupons de crédit','Confirmer la création de ces coupons ?');
 const inventory=panel(root,'Coupons de crédit · '+(c.vouchers||[]).length);
 for(const v of c.vouchers||[]){
  const li=line(inventory,v.code+' · '+v.label+' · '+(v.redeemedByAccount?'Utilisé par '+v.redeemedByAccount:v.enabled?'Disponible':'Désactivé'));
  if(!v.redeemedByAccount)button(li,v.enabled?'Désactiver':'Réactiver',()=>execute('credit.enable',{code:v.code,enabled:!v.enabled}));
 }
 const log=panel(root,'Mouvements de crédit · '+(c.entries||[]).length);
 for(const entry of c.entries||[])line(log,new Date(entry.atMillis).toLocaleString('fr-FR')+' · N° '+entry.number+' · '+entry.label);
}

function planEditor(root,media,state,plan){
 const prefix=media?'media.':'',p=plan||{};
 const fields=[['name','Nom'],['price','Prix ('+(state.credit?.code||'XPF')+') · 0 pour un code dédié uniquement']];
 if(!plan)fields.unshift(['id','Identifiant unique']);
 if(media)fields.push(['durationMinutes','Durée (minutes)','number',1]);
 else fields.push(['kind','Type',[['DATA','DATA'],['UNLIMITED','Illimité'],['DATA_EXTENSION','Prolongation DATA']]],
 ['durationDays','Durée (jours)','number',1],['downloadBps','Réception (Mbit/s)','number'],['uploadBps','Envoi (Mbit/s)','number'],['quotaBytes','Quota DATA (Go)','number']);
 editor(panel(root,plan?'Modifier '+p.name:'Créer une offre '+(media?'média':'Internet')),prefix+'offer.upsert',fields,
 {downloadBps:2000000,uploadBps:1000000,quotaBytes:12000000000,...p,price:p.price??p.priceXpf??'0'},
 {unit:state.credit?denomination(state.credit):'XPF:2',...(plan?{id:p.id}:{})},'Enregistrer','Créer ou remplacer cette offre ?');
 if(plan)button(root,'Supprimer',()=>{if(confirm('Supprimer '+p.name+' ?'))execute(prefix+'offer.delete',{id:p.id});});
}
async function browse(root,id,parentUri=''){
 if(busy||!token)return;setBusy(true);
 try{
  const {payload:p}=await command('media.browse',{parentUri});
  root.replaceChildren();
  if(p.currentUri)button(root,'Utiliser '+p.currentName,()=>execute('media.folder.source',{id,treeUri:p.currentUri}));
  for(const entry of p.entries||[])button(root,entry.name,()=>browse(root,id,entry.uri));
  if(!root.childNodes.length)root.textContent='Autorisez un dossier sur le routeur.';
 }catch(e){report(e.message);}finally{setBusy(false);}
}
async function upload(folderId,file){
 if(!file||!file.size||busy||!token)return;
 setBusy(true);
 let query='';
 const post=(path,data)=>api('/files/upload/'+path,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(data)},true);
 try{
  const hash=CryptoJS.algo.SHA256.create();
  const start=await post('start',{folderId,fileName:file.name,mimeType:file.type||'application/octet-stream',sizeBytes:file.size});
  query='?id='+encodeURIComponent(start.id);
  const step=Math.min(1048576,start.chunkBytes||1048576);
  for(let offset=0;offset<file.size;){
   const bytes=await file.slice(offset,offset+step).arrayBuffer();
   hash.update(CryptoJS.lib.WordArray.create(bytes));
   const next=offset+bytes.byteLength;
   for(let attempt=0;;attempt++){
    try{
     const r=await api('/files/upload/chunk'+query+'&offset='+offset,{method:'PUT',body:bytes,headers:{'Content-Type':'application/octet-stream'}},true);
     if(r.receivedBytes!==next)throw new Error('Bloc incomplet.');
     break;
    }catch(e){
     if(!token||attempt>=2)throw e;
     const status=await api('/files/upload/status'+query,{},true);
     if(status.receivedBytes===next)break;
     if(status.receivedBytes!==offset)throw e;
    }
   }
   offset=next;report('Transfert '+Math.floor(100*offset/file.size)+' %');
  }
  const sha256=hash.finalize().toString();
  const result=await post('finish'+query,{sha256});
  query='';
  if(result.sha256!==sha256)throw new Error('Empreinte différente.');
  report(result.fileName+' · SHA-256 '+sha256);
 }catch(e){
  if(query&&token)await api('/files/upload'+query,{method:'DELETE'},true).catch(()=>{});
  report(e.message);
 }finally{setBusy(false);}
}
function controls(state,traffic){
 const root=byId('controls');root.replaceChildren();
 creditTools(root,state.credit);
 const sessions=panel(root,'Sessions et caméras');
 for(const s of traffic.portalAuthorizations||[]){
  const li=line(sessions,s.accountNumber+' · '+s.ip+' · '+s.presence+' · DATA '+s.sessionDataUsedBytes+' octets');
  button(li,'Déconnecter',()=>execute('session.disconnect',{ip:s.ip}));
 }
 const accounts=(state.accounts||[]).map(a=>[a.number,a.number+' '+a.name]);
 for(const c of traffic.associatedClients||[]){
  const d=panel(sessions,c.ip+' · '+c.mac);
  editor(d,'camera.enroll',[['number','Compte',accounts],['pin','PIN','password']],{},{ip:c.ip,mac:c.mac},'Associer la caméra');
 }
 const media=state.media||{},m=panel(root,'Média · '+(media.summary?.total||0)+' fichiers');
 button(m,media.enabled?'Désactiver le média':'Activer le média',()=>execute('media.enable',{enabled:!media.enabled}));
 button(m,'Réindexer',()=>execute('media.scan',{}));
 const fields=[['name','Nom'],['kind','Type',[['films','Films'],['series','Séries'],['music','Musique']]]];
 editor(panel(m,'Ajouter un dossier'),'media.folder.create',fields);
 for(const f of media.folders||[]){
  const d=panel(m,f.name+' · '+(f.enabled?'actif':'désactivé')),id=f.id;
  editor(d,'media.folder.update',[...fields,['allowedAccounts','Comptes séparés par des virgules (vide = tous)']],f,{id});
  button(d,f.enabled?'Désactiver':'Activer',()=>execute('media.folder.update',{id,enabled:!f.enabled}));
  button(d,'Supprimer',()=>{if(confirm('Retirer '+f.name+' ?'))execute('media.folder.delete',{id});});
  const source=document.createElement('div');source.textContent=f.treeUri||'Aucune source';
  button(d,'Parcourir les sources',()=>browse(source,id));d.append(source);
  if(f.writable&&f.treeUri){
   const file=document.createElement('input');file.type='file';d.append(file);
   button(d,'Envoyer au routeur',()=>upload(id,file.files[0]));
  }
 }
 if(typeof state.portal?.html==='string')editor(panel(root,'Portail personnalisé'),'portal.set',
 [['title','Titre'],['message','Message'],['html','HTML personnalisé','area']],state.portal,{},'Enregistrer le portail','Confirmer le remplacement du portail ?');
 const diag=panel(root,'Diagnostic réseau et média');
 for(const [label,n] of [['Envoi',traffic.totalUpBytes],['Réception',traffic.totalDownBytes],['DNS non attribué',traffic.unattributedDnsBytes]])line(diag,label+' · '+(n??0)+' octets');
 for(const event of traffic.mediaDiagnostics||[])line(diag,new Date(event.atMillis).toLocaleString('fr-FR')+' · '+event.clientIp+' · '+event.path+' · '+event.result);
 const info=panel(diag,'État détaillé du routeur');
 const pre=document.createElement('pre');pre.textContent=JSON.stringify({...state,portal:undefined,traffic},null,2);info.append(pre);
}
function accountTools(li,a,state,traffic){
 const number=a.number,d=panel(li,'Solde et recharges · '+a.dataBalanceBytes+' octets'+(a.creditBalance?' · '+a.creditBalance:''));
 if(a.creditBalance)line(d,'Crédit disponible · '+a.creditBalance);
 for(const entry of state.credit?.entries||[])if(entry.number===number)line(d,new Date(entry.atMillis).toLocaleString('fr-FR')+' · '+entry.label);
 for(const [key,label] of [['dataValidUntilMillis','DATA'],['unlimitedUntilMillis','Illimité'],['mediaUntilMillis','Média']])
  if(a[key])line(d,label+' jusqu’au '+new Date(a[key]).toLocaleString('fr-FR'));
 for(const s of traffic.portalAuthorizations||[])if(s.accountNumber===number){
  line(d,s.ip+' · '+s.presence+' · ↓ '+s.downloadBps/1e6+' / ↑ '+s.uploadBps/1e6+' Mbit/s · '+s.sessionDataUsedBytes+' octets DATA');
 }
 if(a.cameraMac)button(d,'Retirer la caméra '+a.cameraMac,()=>execute('camera.remove',{number}));
 editor(d,'account.coupon.redeem',[['code','Code Internet, média ou crédit']],{},{number},'Utiliser','Appliquer ce code au compte '+number+' ?');
 for(const [plans,action,label] of [[state.offers,'account.coupon.issue','Internet'],[state.mediaOffers,'account.coupon.media.issue','Média']])
  if(plans?.length)editor(d,action,[['offerId',label,plans.map(p=>[p.id,p.name+' · '+showPrice(p,state)])]],{},{number},'Recharger','Confirmer la recharge du compte '+number+' ?');
 const history=[...(state.vouchers||[]),...(state.mediaVouchers||[])].filter(v=>v.redeemedByAccount===number).sort((x,y)=>y.redeemedAtMillis-x.redeemedAtMillis);
 for(const v of history)line(d,new Date(v.redeemedAtMillis).toLocaleString('fr-FR')+' · '+v.snapshotName+' · '+v.code+' · '+(v.snapshotTariff||v.snapshotPriceXpf+' F CFP'));
}
function renderVouchers(state,media){
 const offers=byId(media?'mediaOffers':'offers'),vouchers=byId(media?'mediaVouchers':'vouchers');
 const prefix=media?'media.':'';
 offers.replaceChildren();vouchers.replaceChildren();planEditor(offers,media,state);
 const plans=media?state.mediaOffers:state.offers,inventory=media?state.mediaVouchers:state.vouchers;
 if(Array.isArray(plans))for(const plan of plans){if(!plan||!plan.id)continue;
  const li=line(offers,String(plan.name||plan.id)+' · '+showPrice(plan,state));
  planEditor(li,media,state,plan);
  button(li,'Générer des vouchers',()=>{const raw=window.prompt('Nombre de vouchers (1 à 100)','1');if(raw===null)return;const count=Number(raw);if(!Number.isInteger(count)||count<1||count>100){report('Nombre invalide.');return;}execute(prefix+'voucher.generate',{offerId:String(plan.id),count});});
 }
 if(Array.isArray(inventory))for(const v of inventory){if(!v||!v.code)continue;
  const used=String(v.redeemedByAccount||'');const enabled=v.enabled!==false;
  const li=line(vouchers,String(v.code)+' · '+String(v.snapshotName||v.offerId||'')+' · '+(used?'Utilisé par '+used:enabled?'Disponible':'Désactivé'));
  if(!used)button(li,enabled?'Désactiver':'Réactiver',()=>execute(prefix+'voucher.enable',{code:String(v.code),enabled:!enabled}));
 }
}
async function refresh(){
  const result=await api('/state',{},true),state=result.state||{},traffic=result.traffic||{};
  byId('router').textContent=result.routerName||'Shizzi';
  const summary=byId('summary'),accounts=byId('accounts');
  summary.replaceChildren();accounts.replaceChildren();
  for(const [label,value] of [['Comptes',state.accounts],['Offres Internet',state.offers],['Vouchers Internet',state.vouchers],['Offres média',state.mediaOffers],['Vouchers média',state.mediaVouchers],['Appareils associés',traffic.associatedClients],['Sessions portail',traffic.portalAuthorizations]]){
    line(summary,label+' : '+(Array.isArray(value)?value.length:'indisponible'));
  }
  if(state.battery&&state.battery.available)line(summary,'Batterie : '+state.battery.percent+' %');
  const selector=byId('editNumber'),selected=selector.value;selector.replaceChildren();
  if(Array.isArray(state.accounts))for(const a of state.accounts){if(!a||!a.number)continue;
    const number=String(a.number),enabled=!!a.enabled;
    const li=line(accounts,number+' · '+String(a.name??'')+' · '+(enabled?'actif':'désactivé'));
    accountTools(li,a,state,traffic);
    const option=document.createElement('option');option.value=number;option.textContent=number+' · '+String(a.name??'');selector.append(option);
    button(li,enabled?'Suspendre':'Activer',()=>execute('account.enable',{number,enabled:!enabled}));
    button(li,'Déconnecter',()=>execute('account.disconnect',{number}));
    button(li,'Supprimer',()=>{if(window.confirm('Supprimer le compte '+number+' ?'))execute('account.delete',{number});});
  }
  if(Array.from(selector.options).some(o=>o.value===selected))selector.value=selected;
  controls(state,traffic);
  renderVouchers(state,false);renderVouchers(state,true);
  if(state.remoteAdmin&&state.remoteAdmin.username&&!byId('adminUsername').value)byId('adminUsername').value=String(state.remoteAdmin.username);
  report('État actualisé.');
}
window.addEventListener('pagehide',()=>{
 if(token)api('/logout',{method:'POST',keepalive:true},true).catch(()=>{});
 clearSession();
});
async function signout(){
  try{if(token)await api('/logout',{method:'POST'},true);}
  finally{clearSession();}
}
byId('login').addEventListener('submit',async e=>{
  e.preventDefault();if(busy)return;
  if(!window.isSecureContext||!window.crypto||!crypto.subtle){report('HTTPS avec certificat reconnu par le navigateur nécessaire.');return;}
  setBusy(true);
  const username=byId('username').value.trim();
  let password=byId('password').value;
  clearSession();
  // Password remains only in memory during the cryptographic challenge.
  try{
    const c=await api('/challenge?username='+encodeURIComponent(username));
    if(!c.salt||!c.nonce)throw new Error('Défi Shizzi invalide.');
    const p=await proof(c.salt,password,c.nonce,c.iterations??0);
    password='';
    const result=await api('/login',{method:'POST',body:new URLSearchParams({username,nonce:c.nonce,proof:p})});
    if(typeof result.token!=='string'||!result.token)throw new Error('Session non délivrée.');
    token=result.token;byId('login').hidden=true;byId('dashboard').hidden=false;
    await refresh();
  }catch(err){report(err.message||'Connexion impossible.');}
  finally{password='';byId('password').value='';setBusy(false);}
});
byId('accountCreate').addEventListener('submit',e=>{e.preventDefault();if(busy||!token)return;const number=byId('newNumber').value.trim(),name=byId('newName').value.trim(),pin=byId('newPin').value;byId('newPin').value='';if(!number||!name||!pin){report('Champs obligatoires.');return;}execute('account.create',{number,name,pin});});
byId('accountEdit').addEventListener('submit',e=>e.preventDefault());
byId('rename').addEventListener('click',()=>{const number=byId('editNumber').value,name=byId('editName').value.trim();if(number&&name)execute('account.rename',{number,name});});
byId('pin').addEventListener('click',()=>{const number=byId('editNumber').value,pin=byId('editPin').value;byId('editPin').value='';if(number&&pin)execute('account.pin',{number,pin});});
byId('credentials').addEventListener('submit',e=>{e.preventDefault();if(busy||!token)return;const username=byId('adminUsername').value.trim(),password=byId('adminPassword').value;byId('adminPassword').value='';if(!username||password.length<8){report('Identifiants invalides.');return;}if(window.confirm('Changer les identifiants Admin sur le routeur ? Les sessions pourront être révoquées.'))execute('admin.credentials',{username,password});});
byId('refresh').addEventListener('click',async()=>{if(busy)return;setBusy(true);try{await refresh();}catch(e){report(e.message);}finally{setBusy(false);}});
byId('logout').addEventListener('click',async()=>{if(busy)return;setBusy(true);try{await signout();report('Déconnecté.');}catch(e){report('Session locale effacée. Révocation serveur non confirmée.');}finally{setBusy(false);}});
if(!window.isSecureContext||!window.crypto||!crypto.subtle){byId('signin').disabled=true;report('HTTPS avec certificat reconnu par le navigateur nécessaire.');}
})();
</script></body></html>`
