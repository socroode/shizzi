from playwright.sync_api import sync_playwright
import json,hashlib
html=open('datapath/admin_web.go').read().split('const adminWebHTML = `')[1].split('`')[0].replace('__SHIZZI_NONCE__','YWJjZGVm')
state=dict(credit=dict(enabled=True,code='EUR',symbol='€',decimals=2,vouchers=[],entries=[]),accounts=[dict(number='42',name='<script>fail()</script>',enabled=True,dataBalanceBytes=15000)],portal=dict(title='test',message='您好',html='<html>客户\r\nBienvenue</html>'),offers=[dict(id='a',kind='DATA',name='Data',priceXpf=300,durationDays=5,quotaBytes=200)],media=dict(folders=[dict(id='x',name='Film',writable=True,treeUri='a',kind='films')]))
calls=[];errors=[];data=b'1234567890'*100000
def route(r):
 q=r.request
 assert q.url.startswith('https://192.0.2.1/')
 path=q.url.split('/')[-1].split('?')[0]
 if path=='admin':return r.fulfill(body=html,content_type='text/html',headers={'Content-Security-Policy':"default-src 'none'; script-src 'nonce-YWJjZGVm'; style-src 'nonce-YWJjZGVm'; connect-src 'self'; form-action 'none'; base-uri 'none'; frame-ancestors 'none'"})
 if path=='portal-crypto.js':return r.fulfill(path='datapath/portal_crypto.js',content_type='application/javascript')
 if path not in ['challenge','login']:assert q.headers.get('x-shizzi-admin-token')=='abc'
 if path in ['command','finish']:calls.append(q.post_data_json)
 res=dict(ok=True,token='abc',nonce='xyz',salt='123',iterations=120000,state=state,id='a',success=True,chunkBytes=200000,sha256=hashlib.sha256(data).hexdigest(),fileName='test.mp4')
 if path=='chunk':res['receivedBytes']=int(q.url.split('offset=')[1])+len(q.post_data_buffer)
 r.fulfill(json=res)
with sync_playwright() as p:
 b=p.chromium.launch(executable_path='/usr/bin/google-chrome')
 t=b.new_page(viewport={'width':360,'height':800});t.set_default_timeout(15000);t.route('**/*',route);t.on('pageerror',lambda e:errors.append(e));t.on('dialog',lambda d:d.accept())
 t.goto('https://192.0.2.1/admin');t.fill('#username','admin');t.fill('#password','test');t.click('#signin');t.wait_for_selector('#accounts li');print(errors)
 t.get_by_text('Portail personnalisé',exact=True).click();t.get_by_text('Enregistrer le portail').click();t.wait_for_selector('#refresh:enabled');assert calls[-1]['params']==state['portal']
 t.get_by_text('Modifier Data',exact=True).click()
 form=t.locator('#offers form').last
 form.get_by_label('Prix').fill('7,25')
 form.get_by_label('Réception').fill('2.5')
 form.get_by_label('Quota').fill('1.25')
 form.get_by_text('Enregistrer').click()
 t.wait_for_selector('#refresh:enabled')
 assert calls[-1]['action']=='offer.upsert' and calls[-1]['params']['quotaBytes']==1250000000 and calls[-1]['params']['downloadBps']==2500000
 assert calls[-1]['params']['price']=='7,25' and calls[-1]['params']['unit']=='EUR:2'
 t.get_by_text('Crédit prépayé · EUR · actif',exact=True).click()
 t.get_by_label('Montant du coupon').fill('12.50')
 t.get_by_text('Générer les coupons de crédit').click()
 t.wait_for_selector('#refresh:enabled')
 assert calls[-1]==dict(action='credit.generate',params=dict(amount='12.50',count=1,unit='EUR:2'))
 t.get_by_text('Crédit prépayé · EUR · actif',exact=True).click()
 t.get_by_label('Devise du routeur').select_option('CNY')
 t.get_by_text('Enregistrer les paramètres de crédit').click()
 t.wait_for_selector('#refresh:enabled')
 assert calls[-1]['params']==dict(code='CNY',symbol='¥',decimals=2,enabled=True,unit='EUR:2',resetPrices=True)
 t.get_by_text('Média · 0 fichiers').click();t.get_by_text('Film · désactivé').click();t.locator('input[type=file]').set_input_files(dict(name='test.mp4',mimeType='video/mp4',buffer=data));t.get_by_text('Envoyer au routeur').click();t.wait_for_selector('#refresh:enabled');print(t.inner_text('#message'),errors);assert calls[-1]['sha256']==hashlib.sha256(data).hexdigest()
 t.click('#logout');t.wait_for_selector('#login');assert not t.inner_text('#controls') and not errors
 print('OK')
