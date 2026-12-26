import test from 'node:test';
import assert from 'node:assert/strict';
import { placeRouteDraft, contactHandoffDraft, appSearchDraft, EMPTY_REVIEW, PHONE_REVIEW_MS, PHONE_COMMAND_LIMIT, phoneCommand, pickedApp, spokenYouTubeDraft, youtubeSearch, reviewStep, launchReview } from '../src/phoneCommandCore.ts';

const uuid = 'ad64373c-956a-41e8-8348-c2bfb1fd18fa';
const choice = { id: 'picked:' + uuid, label: 'Audio Notes', packageName: 'dev.example.app' };
const native = { token: uuid, label: 'Camera', packageName: 'com.example.camera' };
const prep = (text = 'open camera', selected = null) => reviewStep(EMPTY_REVIEW, { type: 'prepare', command: phoneCommand(text, selected) });
const resolve = (state, raw = native, now = 100) => reviewStep(state, { type: 'resolved', revision: state.revision, raw, now });
const confirm = (state, now = 130) => reviewStep(state, { type: 'confirm', revision: state.revision, now });

test('final spoken and typed localized single commands resolve only to public launcher intents', () => {
  for (const [phrase, target] of [
    ['Open CAMERA.', 'camera'], ['please launch   camera', 'camera'], ['camera kholo', 'camera'], ['कैमरा खोल दो।', 'camera'],
    ['वीडियो कैमरा खोलें', 'video-camera'], ['video camera open karo', 'video-camera'], ['वीडियो मोड खोलो', 'video-camera'],
    ['open bluetooth','bluetooth-settings'], ['ब्लूटूथ खोलो','bluetooth-settings'], ['wifi kholo','wifi-settings'],
    ['open display settings','display-settings'], ['बैटरी सेवर खोलो','battery-settings'],
    ['open phone settings', 'settings'], ['सेटिंग्स खोलो', 'settings'], ['launch YouTube', 'youtube'],
    ['यू ट्यूब खोलो', 'youtube'], ['कैलकुलेटर खोलो', 'calculator'], ['start calculator', 'calculator'],
  ]) assert.equal(phoneCommand(phrase)?.target, target, phrase);
});

test('speech never becomes freeform platform instructions, URIs or chained actions', () => {
  for (const text of [undefined, '', 'not open camera', 'open cameras', 'Open camera and take photo',
    'record a video', 'take a picture', 'send a message', 'open camera\nand press', 'open camera\u202e',
    'open https://example.com', 'open intent://camera', 'open com.example.app', 'open camera?topic=1',
    'open ' + 'a'.repeat(PHONE_COMMAND_LIMIT), 'camera', 'yes', 'confirm and open', 'open selected app info']) assert.equal(phoneCommand(text), null);
});

test('arbitrary launcher is only available through exact selected ID and package, not a package list', () => {
  assert.deepEqual(pickedApp(choice), choice);
  for (const text of ['open Audio Notes', 'open selected app', 'ऑडियो नोट्स खोलो']) {
    const s = text.startsWith('ऑ') ? { ...choice, label: 'ऑडियो नोट्स' } : choice;
    const command = phoneCommand(text, s); assert.equal(command.target, choice.id); assert.equal(command.expectedPackage, choice.packageName);
  }
  assert.equal(phoneCommand('open audio note', choice), null);
  const info = phoneCommand('open selected app info', choice);
  assert.equal(info.target, 'app-info:' + uuid); assert.equal(info.expectedPackage, choice.packageName);
  assert.equal(resolve(prep('open selected app info', choice), { ...native, packageName: 'com.example.other' }).phase, 'unavailable');
  const duplicate = { ...choice, label: 'YouTube' };
  assert.equal(phoneCommand('open YouTube', duplicate), null);
  assert.equal(phoneCommand('open selected app', duplicate).target, duplicate.id);
  const forged = { ...choice, id: 'picked:com.example.app' };
  assert.equal(phoneCommand('open Audio Notes', forged), null);
  for (const bad of [{ ...choice, label: 'a\u200Bb' }, { ...choice, packageName: 'intent://example' }, [], null,
    Object.create({ ...choice })]) assert.equal(pickedApp(bad), null);
});

test('selected launcher preview requires matching package and a genuine-shaped native one-use receipt', () => {
  const p = prep('open audio notes', choice);
  assert.equal(resolve(p, native).phase, 'unavailable');
  const ok = resolve(p, { ...native, label: choice.label, packageName: choice.packageName });
  assert.equal(ok.phase, 'review'); assert.equal(ok.preview.packageName, choice.packageName);
  for (const bad of [null, {}, { ...native, token: '' }, { ...native, token: 'https://x' }, { ...native, label: 'a\ntext' },
    { ...native, packageName: 'other app' }, { get token() { throw Error('getters must not execute'); }, label: 'A', packageName: 'a.b' }]) {
    assert.equal(launchReview(bad), null);
  }
});

test('speech -> resolved native destination -> separate fresh confirmation -> dispatch acknowledgment', () => {
  const resolving = prep();
  assert.equal(resolving.phase, 'resolving');
  assert.equal(confirm(resolving), resolving);
  const reviewed = resolve(resolving); assert.equal(reviewed.phase, 'review');
  const opening = confirm(reviewed); assert.equal(opening.phase, 'opening');
  assert.equal(opening.preview, undefined);
  assert.equal(confirm(opening), opening);
  assert.equal(reviewStep(opening, { type: 'focusLost' }), opening);
  assert.equal(reviewStep(opening, { type: 'prepare', command: phoneCommand('open settings') }), opening);
  assert.equal(reviewStep(opening, { type: 'finished', revision: opening.revision, accepted: true }).phase, 'accepted');
  assert.equal(reviewStep(opening, { type: 'finished', revision: opening.revision, accepted: false }).phase, 'unavailable');
});

test('edit, focus loss, stop, expiry and superseding requests cannot consume a stale approval', () => {
  const a = prep(), b = resolve(a);
  const canceled = reviewStep(b, { type: 'invalidate' });
  const blurred = reviewStep(b, { type: 'focusLost' });
  assert.equal(blurred.phase, 'idle');
  assert.equal(reviewStep(blurred, { type: 'confirm', revision: b.revision, now: 130 }), blurred);
  assert.equal(reviewStep(canceled, { type: 'confirm', revision: b.revision, now: 150 }), canceled);
  const changed = reviewStep(a, { type: 'prepare', command: phoneCommand('open settings') });
  assert.equal(reviewStep(changed, { type: 'resolved', revision: a.revision, raw: native, now: 100 }), changed);
  assert.equal(confirm(b, 100 + PHONE_REVIEW_MS).phase, 'unavailable');
  assert.equal(confirm(b, 99).phase, 'unavailable'); assert.equal(confirm(b, NaN).phase, 'unavailable');
  assert.equal(confirm(b, 100 + PHONE_REVIEW_MS - 1).phase, 'opening'); assert.equal(resolve(a, native, Infinity).phase, 'unavailable');
});

test('wrong destination labels cannot cross commands, including selected app and Android app info', () => {
  const p = prep('open settings');
  assert.equal(resolve(p, native).phase, 'unavailable');
  assert.equal(resolve(p, {...native,label:'Settings',packageName:'com.android.settings'}).phase,'review');
  const picked = prep('open selected app', choice), info = prep('open selected app info',choice);
  const app = {...native,label:choice.label,packageName:choice.packageName};
  assert.equal(resolve(info,app).phase,'unavailable');
  assert.equal(resolve(info,{...app,label:'App info: '+choice.label}).phase,'review');
  assert.equal(resolve(picked,{...app,label:'App info: '+choice.label}).phase,'unavailable');
});

test('YouTube search terms are editable bounded data, not Android link/launch commands', () => {
  for (const words of ['Beyoncé 🎵', 'C++ & R&D', 'one?x=2&a=4#anchor', 'कैमरा वीडियो', 'x'.repeat(100)]) {
    assert.equal(youtubeSearch(words)?.query, words);
    assert.equal(spokenYouTubeDraft('Search YouTube for ' + words), words);
    assert.equal(phoneCommand('Search YouTube for ' + words), null);
  }
  assert.equal(spokenYouTubeDraft('यूट्यूब पर सुनहरा संगीत खोजो'), 'सुनहरा संगीत');
  assert.equal(spokenYouTubeDraft('YouTube par Hindi songs search karo'), 'Hindi songs');
  for (const v of ['', ' space', 'x'.repeat(101),'two\nlines','x\u202Ey','x\u0000y','a\ud800','a\u00ady']) assert.equal(youtubeSearch(v), null);
  assert.equal(spokenYouTubeDraft('play YouTube for cats'),null);
  assert.equal(spokenYouTubeDraft('search YouTube for '),null);
  assert.equal(spokenYouTubeDraft('search YouTube for cats\nand share'),null);
});
test('search preview binds the exact words and official package separately from YouTube launcher', () => {
  const q='C++ & R&D?'; const command=youtubeSearch(q), search=reviewStep(EMPTY_REVIEW,{type:'prepare',command});
  const packet={...native,packageName:'com.google.android.youtube',label:'YouTube search',query:q};
  assert.equal(resolve(search,packet).phase,'review');
  for (const bad of [{...packet,query:'c++ & r&d?'},{...packet,query:q+' '},{...packet,packageName:'com.android.browser'},
    {...packet,label:'YouTube'},{...packet,query:undefined},{...packet,get query(){throw Error('getter');}}]) {
    assert.equal(resolve(search,bad).phase,'unavailable');
  }
  assert.equal(resolve(prep('open youtube'),{...packet,label:'YouTube'}).phase,'unavailable');
  const reviewed=resolve(search,packet), amended=reviewStep(reviewed,{type:'invalidate'});
  assert.equal(reviewStep(amended,{type:'confirm',revision:reviewed.revision,now:101}),amended);
  assert.equal(confirm(reviewed).phase,'opening');
});

test('unknown launcher names become local filter drafts only, never authority to launch',()=>{
  for(const [text,name] of [['open Google Maps','google maps'],['मैप्स खोलो','मैप्स'],['WhatsApp kholo','whatsapp']]){
    assert.equal(appSearchDraft(text),name);
    assert.equal(phoneCommand(text),null);
  }
  for(const text of ['open camera','open com.any.app','open youtube and tap','open Mail aur delete','open https://a','send hello','open '+'x'.repeat(49)])
    assert.equal(appSearchDraft(text),null);
});

import { chromeSearch, spokenChromeDraft, whatsappDraft } from '../src/phoneCommandCore.ts';
import { phoneIntent } from '../src/voiceIntent.ts';

test('English, Hindi and Hinglish searches are editable local drafts bound to the selected provider',()=>{
  for(const [phrase,query] of [
    ['Chrome mein Delhi ka weather search karo','Delhi ka weather'],
    ['Open Chrome and search for Delhi weather','Delhi weather'],
    ['Search Chrome for Delhi weather','Delhi weather'],
    ['क्रोम में दिल्ली का मौसम सर्च करो','दिल्ली का मौसम'],
  ]){
    assert.equal(spokenChromeDraft(phrase),query);
    assert.deepEqual(phoneIntent(phrase),{kind:'launcher',draft:phrase});
    assert.equal(spokenYouTubeDraft(phrase),null);
    const command=chromeSearch(query);
    const state=reviewStep(EMPTY_REVIEW,{type:'prepare',command});
    const raw={token:uuid,packageName:'com.android.chrome',label:'Chrome search',query};
    assert.equal(resolve(state,raw).phase,'review');
    for(const change of [{packageName:'com.google.android.youtube'},{query:query+'?'},{label:'YouTube search'}])
      assert.equal(resolve(state,{...raw,...change}).phase,'unavailable');
  }
  assert.equal(spokenYouTubeDraft('YouTube kholo aur electric cars search karo'),'electric cars');
  assert.equal(spokenYouTubeDraft('Open YouTube and search for electric cars'),'electric cars');
  assert.equal(spokenChromeDraft('open chrome'),null);
  assert.equal(spokenChromeDraft('search Chrome for '+'a'.repeat(101)),null);
});
test('WhatsApp contact is a local reminder, never an ID or part of the message body',()=>{
  for(const [phrase,contact,text] of [
    ['WhatsApp mein Rahul ko message draft karo ki main late hoon','Rahul','main late hoon'],
    ['Draft a WhatsApp message to Rahul Singh saying I am late','Rahul Singh','I am late'],
    ['व्हाट्सएप में राहुल को मैसेज ड्राफ्ट करो कि मैं देर से आऊंगा','राहुल','मैं देर से आऊंगा'],
  ]){
    assert.deepEqual(whatsappDraft(phrase),{contact,text});
    assert.equal(phoneIntent(phrase).kind,'launcher');
    assert.equal(phoneCommand(phrase),null);
  }
  for(const phrase of ['WhatsApp send Hello','Draft a WhatsApp message to Greg and Ari saying hello',
      'Draft a WhatsApp message to Ari saying My OTP is 123456','WhatsApp mein Rahul ko message draft karo ki x\ny']){
    assert.equal(whatsappDraft(phrase),null);
    assert.equal(phoneIntent(phrase)?.kind,'unsupported');
  }
});
test('rear and front camera instructions route to local review screens only',()=>{
  for(const phrase of ['back camera kholo','रियर कैमरा खोलो','open the rear camera'])
    assert.deepEqual(phoneIntent(phrase),{kind:'media',entry:'rear-camera'});
  assert.deepEqual(phoneIntent('Front camera se meri photo lo'),{kind:'media',entry:'front-camera'});
});

test('spoken contact handoffs create inert typed drafts and contact-name reminders only',()=>{
  assert.deepEqual(contactHandoffDraft('Draft an SMS to Rahul saying I am late'),{mode:'sms',contact:'Rahul',text:'I am late'});
  assert.deepEqual(contactHandoffDraft('Rahul ko SMS draft karo ki main late hoon'),{mode:'sms',contact:'Rahul',text:'main late hoon'});
  assert.deepEqual(contactHandoffDraft('रीना को एसएमएस ड्राफ्ट करो कि मैं देर से आऊँगा'),{mode:'sms',contact:'रीना',text:'मैं देर से आऊँगा'});
  for(const phrase of ['open the dialer for Anmol','Anmol ka dialer kholo'])
    assert.deepEqual(contactHandoffDraft(phrase),{mode:'dial',contact:'Anmol',text:''});
  assert.deepEqual(contactHandoffDraft('रवि का डायलर खोलो'),{mode:'dial',contact:'रवि',text:''});
  for(const bad of [null,'Send Rahul an SMS now','call 911','Open the dialer for Rahul and Rohit','Draft SMS to 12345 saying hi',
    'Draft SMS to Rahul saying OTP', 'Draft SMS to Rahul saying 1 2 3 4', 'Draft SMS to Rahul saying hello\nworld',
    'Draft SMS to Rahul saying sk-abcdef','Draft SMS to Rahul saying '+'x'.repeat(200)])
    assert.equal(contactHandoffDraft(bad),null,JSON.stringify(bad));
});

test('route preview requires two explicit public place names, supports local languages and never infers origin',()=>{
  const expected={mode:'route',origin:'India Gate',destination:'Lotus Temple'};
  for(const phrase of ['Show directions from India Gate to Lotus Temple','India Gate se Lotus Temple tak rasta dikhao'])
    assert.deepEqual(placeRouteDraft(phrase),expected);
  assert.deepEqual(placeRouteDraft('इंडिया गेट से कमल मंदिर तक रास्ता दिखाओ'),{mode:'route',origin:'इंडिया गेट',destination:'कमल मंदिर'});
  for(const phrase of ['Show directions to Lotus Temple','Show directions from current location to Lotus Temple','meri location se India Gate tak rasta dikhao','Show directions from my house to Lotus Temple','घर से कमल मंदिर तक रास्ता दिखाओ',
    'Show directions from https://example.com to Lotus Temple','Show directions from 1,3 to Lotus Temple','Show directions from Delhi to Delhi',
    'Show directions from Delhi to Agra to Jaipur','Start navigation from Delhi to Agra'])assert.equal(placeRouteDraft(phrase),null,phrase);
});
