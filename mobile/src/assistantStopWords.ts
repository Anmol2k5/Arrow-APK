// Whole-utterance local commands only. Don't reinterpret quoted/search text or
// a model response as authority to cancel a task. Plain dictation can opt into
// addressed-only mode so a note containing “stop” remains editable text.
const address=/^(?:(?:hey|हे|हाय)[ ,]+)?(?:arrow|aero|एरो|ऐरो)(?:[ ,]+|$)/iu;
const stop=/^(?:please )?(?:stop|stop everything|stop listening|stop arrow|stop buddy|stop this task|stop this workflow|stop scene|end conversation|cancel|cancel task|cancel this task|cancel karo|stop karo|ruk ja|ruk jao|ruk jaa|ruko|bas|bas karo|suno mat|band (?:karo|kar do)|(?:ye|yeh|is) (?:kaam|task) (?:rok do|band karo)|बस(?: करो)?|रुको|रुक जा(?:ओ)?|रोक दो|रद्द(?: करो)?|कैंसल(?: करो)?|बंद (?:करो|कर दो)|स्टॉप(?: लिसनिंग)?|(?:ये|यह|इस) (?:काम|टास्क) (?:रोक दो|बंद करो))$/iu;

export function assistantStopWords(raw:unknown,addressedOnly=false):boolean {
  if(typeof raw!=='string'||raw.length>160||/[\p{Cc}\p{Cf}]/u.test(raw))return false;
  const normalized=raw.normalize('NFC').trim().replace(/[.!?।]+$/u,'').trim().replace(/ +/g,' ');
  const matched=address.test(normalized);
  if(addressedOnly&&!matched)return false;
  return stop.test(normalized.replace(address,'').trim());
}
