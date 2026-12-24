import { useArrowTheme } from './arrowTheme';
import { useState, useMemo, useEffect } from 'react';
import { AppState, Pressable, StyleSheet, Text, TextInput, View } from 'react-native';
import { cleanMemoryText, MAX_MEMORY_TEXT, memorySlots, memorySlotLabels, searchMemory,
  type AssistantLocalMutation, type AssistantLocalState, type MemorySlot } from './assistantLocalDataCore';

type Edit = { slot: MemorySlot; expected: string | null; input: string };
function Button({title, disabled, onPress}: {title:string; disabled?:boolean; onPress():void}) {
  const {colors}=useArrowTheme(),s=useMemo(()=>makeStyles(colors),[colors]);
  return <Pressable accessibilityRole="button" accessibilityState={{ disabled: !!disabled }}
    disabled={disabled} style={s.button} onPress={onPress}><Text style={s.buttonText}>{title}</Text></Pressable>;
}

/** Mounted only in foreground while local memory is enabled. Never reads from chat or the network. */
export function MemoryCards({state, busy, commit}: {state: AssistantLocalState; busy:boolean;
  commit(op:AssistantLocalMutation, notice:string):Promise<boolean>}) {
  const {colors}=useArrowTheme(),s=useMemo(()=>makeStyles(colors),[colors]);
  const [query, setQuery] = useState('');
  const [edit, setEdit] = useState<Edit|null>(null);
  const [review, setReview] = useState<'save'|'delete'|null>(null);
  const [error, setError] = useState('');
  useEffect(() => {
    const subscription = AppState.addEventListener('change', status => {
      if (status !== 'active') { setQuery(''); setEdit(null); setReview(null); setError(''); }
    });
    return () => subscription.remove();
  }, []);
  const cards = searchMemory(state, query);
  const available = memorySlots.filter(slot => !state.memoryCards?.[slot]);
  function begin(slot: MemorySlot) {
    setError(''); setReview(null);
    const expected = state.memoryCards?.[slot] ?? null;
    setEdit({slot, expected, input: expected ?? ''});
  }
  function prepare() {
    if (!edit) return;
    try { setEdit({...edit,input:cleanMemoryText(edit.input)}); setError(''); setReview('save'); }
    catch { setError('Use a single, nonempty line with no passwords, keys or access tokens.'); }
  }
  async function apply() {
    if (!edit || !review || busy || AppState.currentState !== 'active') return;
    if (await commit({ kind:'memory_card', slot:edit.slot, expected:edit.expected, value:review === 'delete'?null:edit.input },
      review === 'delete'?'Card deleted from this phone.':'Reviewed card saved on this phone.')) {
      setEdit(null); setReview(null); setError('');
    }
  }
  return <View style={s.card}>
    <Text accessibilityRole="header" style={s.heading}>My memory cards</Text>
    <Text style={s.body}>Only notes you type and approve. Search stays on this phone. Cards never become chat context or authorization. Routine and shortcut notes do not run automatically. Don’t store sensitive details.</Text>
    <TextInput style={s.input} value={query} editable={!busy} onChangeText={setQuery} maxLength={100}
      accessibilityLabel="Search local memory cards" placeholder="Find a name, preference or note" placeholderTextColor={colors.muted} />
    {!cards.length && <Text style={s.body}>{query ? 'No matching cards.' : 'No cards saved.'}</Text>}
    {cards.map(({slot, value})=><View key={slot} style={s.card}>
      <Text style={s.heading}>{memorySlotLabels[slot]}</Text><Text selectable style={s.body}>{value}</Text>
      <Button title={'Edit or delete '+memorySlotLabels[slot]} disabled={busy} onPress={()=>begin(slot)} />
    </View>)}
    {!edit && !!available.length && <View style={s.row}>{available.map(slot=>
      <Button key={slot} title={'Add: '+memorySlotLabels[slot]} disabled={busy} onPress={()=>begin(slot)} />)}</View>}
    {edit && <View style={s.card}>
      <Text style={s.heading}>{review === 'delete'?'Delete': review === 'save'?'Review':'Edit'}: {memorySlotLabels[edit.slot]}</Text>
      {review ? <Text selectable style={s.body}>{review === 'delete'?edit.expected:edit.input}</Text> :
        <TextInput style={s.input} value={edit.input} editable={!busy} maxLength={MAX_MEMORY_TEXT} autoCorrect={false}
          autoComplete="off" importantForAutofill="no" accessibilityLabel="Memory card text"
          onChangeText={input=>{setEdit({...edit,input}); setError('');}} />}
      <View style={s.row}>{review ? <>
        <Button title={review === 'delete'?'Confirm delete':'Confirm save on this phone'} disabled={busy} onPress={()=>void apply()} />
        <Button title="Back to editing" disabled={busy} onPress={()=>setReview(null)} />
      </>:<>
        <Button title="Review card" disabled={busy||!edit.input.trim()} onPress={prepare} />
        {edit.expected !== null && <Button title="Review deletion" disabled={busy} onPress={()=>setReview('delete')} />}
      </>}
      <Button title="Cancel card edit" disabled={busy} onPress={()=>{setEdit(null);setReview(null);setError('');}} /></View>
    </View>}
    {!!error && <Text accessibilityLiveRegion="polite" style={s.body}>{error}</Text>}
  </View>;
}
const makeStyles=(c:ReturnType<typeof useArrowTheme>['colors'])=>StyleSheet.create({
  card:{backgroundColor:c.paper,borderRadius:14,borderColor:c.border,borderWidth:1,padding:12,gap:8}, heading:{fontWeight:'700',fontSize:15,color:c.text},
  body:{color:c.muted,fontSize:14}, row:{flexDirection:'row',flexWrap:'wrap',gap:7},
  input:{borderColor:c.border,borderWidth:1,borderRadius:10,minHeight:44,padding:9,color:c.text},
  button:{backgroundColor:c.soft,padding:10,minHeight:44,borderRadius:10,justifyContent:'center'},buttonText:{fontWeight:'600',color:c.navy}
});
