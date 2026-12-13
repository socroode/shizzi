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
</style></head><body>
<h1>Shizzi Admin Web</h1><small>Administration locale · version de développement</small>
<p id="message" role="status" aria-live="polite"></p>
<form id="login" autocomplete="off">
<label for="username">Identifiant administrateur</label><input id="username" required autocomplete="username">
<label for="password">Mot de passe existant</label><input id="password" type="password" required autocomplete="current-password">
<button id="signin" type="submit">Connexion</button>
</form>
<section id="dashboard" hidden>
<h2 id="router">Routeur</h2>
<button id="refresh" type="button">Actualiser</button><button id="logout" type="button">Déconnexion</button>
<h3>Résumé</h3><ul id="summary"></ul><h3>Comptes</h3><ul id="accounts"></ul>
<form id="accountCreate"><h4>Créer un compte</h4><label for="newNumber">Numéro</label><input id="newNumber" required><label for="newName">Nom</label><input id="newName" required><label for="newPin">PIN / mot de passe</label><input id="newPin" type="password" required autocomplete="new-password"><button type="submit">Créer</button></form>
<form id="accountEdit"><h4>Modifier un compte</h4><label for="editNumber">Compte</label><select id="editNumber" required></select><label for="editName">Nouveau nom (facultatif)</label><input id="editName"><button id="rename" type="button">Renommer</button><label for="editPin">Nouveau PIN</label><input id="editPin" type="password" autocomplete="new-password"><button id="pin" type="button">Changer le PIN</button></form>
<h3>Offres Internet</h3><ul id="offers"></ul><h3>Vouchers Internet</h3><ul id="vouchers"></ul><h3>Offres média</h3><ul id="mediaOffers"></ul><h3>Vouchers média</h3><ul id="mediaVouchers"></ul>
<form id="credentials"><h4>Changer les identifiants Admin</h4><label for="adminUsername">Nouvel identifiant</label><input id="adminUsername" required><label for="adminPassword">Nouveau mot de passe (8 caractères minimum)</label><input id="adminPassword" type="password" required minlength="8" autocomplete="new-password"><button type="submit">Changer les identifiants</button></form>
</section>
<noscript>JavaScript est nécessaire. Aucun identifiant ne doit être saisi sans JavaScript.</noscript>
<script nonce="__SHIZZI_NONCE__">
'use strict';
(function(){
const byId=id=>document.getElementById(id);
const enc=new TextEncoder();
const hex=b=>Array.from(new Uint8Array(b),n=>n.toString(16).padStart(2,'0')).join('');
let token='',busy=false;
const report=s=>{byId('message').textContent=s;};
function setBusy(v){busy=v;for(const b of document.querySelectorAll('button'))b.disabled=v;}
function clearSession(){token='';byId('dashboard').hidden=true;byId('login').hidden=false;for(const id of ['summary','accounts','editNumber','offers','vouchers','mediaOffers','mediaVouchers'])byId(id).replaceChildren();byId('router').textContent='Routeur';for(const form of ['accountCreate','accountEdit','credentials'])byId(form).reset();byId('password').value='';}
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
 catch(e){report(e.message||'Résultat non confirmé. Actualisez avant de réessayer.');}
 finally{setBusy(false);}
}
function renderVouchers(state,media){
 const offers=byId(media?'mediaOffers':'offers'),vouchers=byId(media?'mediaVouchers':'vouchers');
 const prefix=media?'media.':'';
 offers.replaceChildren();vouchers.replaceChildren();
 const plans=media?state.mediaOffers:state.offers,inventory=media?state.mediaVouchers:state.vouchers;
 if(Array.isArray(plans))for(const plan of plans){if(!plan||!plan.id)continue;
  const li=line(offers,String(plan.name||plan.id)+' · '+String(plan.priceXpf??'—')+' F CFP');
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
    const option=document.createElement('option');option.value=number;option.textContent=number+' · '+String(a.name??'');selector.append(option);
    button(li,enabled?'Suspendre':'Activer',()=>execute('account.enable',{number,enabled:!enabled}));
    button(li,'Déconnecter',()=>execute('account.disconnect',{number}));
    button(li,'Supprimer',()=>{if(window.confirm('Supprimer le compte '+number+' ?'))execute('account.delete',{number});});
  }
  if(Array.from(selector.options).some(o=>o.value===selected))selector.value=selected;
  renderVouchers(state,false);renderVouchers(state,true);
  if(state.remoteAdmin&&state.remoteAdmin.username&&!byId('adminUsername').value)byId('adminUsername').value=String(state.remoteAdmin.username);
  report('État actualisé.');
}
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
