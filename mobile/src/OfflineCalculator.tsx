import { useEffect, useState } from 'react';
import { Pressable, StyleSheet, Text, TextInput, View } from 'react-native';
import { calculateOffline, MAX_CALCULATOR_INPUT } from './offlineArithmetic';

export function OfflineCalculator({ active }: { active: boolean }) {
  const [open, setOpen] = useState(false);
  const [expression, setExpression] = useState('');
  const [submitted, setSubmitted] = useState(false);
  function clear() {
    setExpression('');
    setSubmitted(false);
  }
  useEffect(() => {
    if (!active) {
      setOpen(false);
      setExpression('');
      setSubmitted(false);
    }
  }, [active]);

  const result = submitted ? calculateOffline(expression) : null;
  return (
    <View style={styles.panel}>
      <Text accessibilityRole="header" style={styles.title}>Offline Calculator</Text>
      <Text style={styles.body}>Calculate inside Arrow without a relay or PC. Nothing is saved or sent.</Text>
      <Pressable accessibilityRole="button" accessibilityState={{ expanded: open }} style={styles.button} onPress={() => {
        if (open) clear();
        setOpen(!open);
      }}><Text style={styles.buttonLabel}>{open ? 'Close calculator' : 'Open calculator'}</Text></Pressable>
      {open && <>
        <TextInput
          accessibilityLabel="One arithmetic expression"
          autoCapitalize="none"
          autoCorrect={false}
          maxLength={MAX_CALCULATOR_INPUT}
          onChangeText={(value) => { setExpression(value); setSubmitted(false); }}
          onSubmitEditing={() => setSubmitted(true)}
          placeholder="e.g. 125 × 8"
          placeholderTextColor="#56596b"
          returnKeyType="done"
          style={styles.input}
          value={expression}
        />
        <Text style={styles.body}>Use two numbers and one operator: +, −, × or ÷. Hindi digits also work.</Text>
        <Pressable accessibilityRole="button" style={styles.button} onPress={() => setSubmitted(true)}>
          <Text style={styles.buttonLabel}>Calculate</Text>
        </Pressable>
        {result && (
          <Text selectable accessibilityLiveRegion="polite" style={[styles.result, !result.ok && styles.error]}>
            {result.ok
              ? (result.rounded ? `Approximate result: ${result.value}` : `Result: ${result.value}`)
              : result.error === 'divide-by-zero'
                ? 'Cannot divide by zero.'
                : 'Enter two numbers with up to 12 whole and 6 fractional digits each.'}
          </Text>
        )}
      </>}
    </View>
  );
}

const styles = StyleSheet.create({
  panel: { gap: 12, borderRadius: 24, backgroundColor: '#fff', borderWidth: 1, borderColor: '#dcdbe5', padding: 20 },
  title: { color: '#171928', fontSize: 15, fontWeight: '700' },
  body: { color: '#56596b', fontSize: 16, lineHeight: 23 },
  input: { minHeight: 48, padding: 12, borderWidth: 1, borderColor: '#dcdbe5', borderRadius: 12, color: '#171928', fontSize: 16 },
  button: { minHeight: 46, justifyContent: 'center', alignItems: 'center', backgroundColor: '#ece8fd', borderRadius: 12, padding: 10 },
  buttonLabel: { color: '#242342', fontWeight: '700', fontSize: 15 },
  result: { color: '#171928', fontSize: 18, fontWeight: '700' },
  error: { color: '#9e382d', fontSize: 16 },
});
