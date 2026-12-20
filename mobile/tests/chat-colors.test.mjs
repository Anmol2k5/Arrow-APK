import { dark, light } from '../src/productPalette.ts';
import assert from 'node:assert/strict';
import test from 'node:test';
function luminance(hex) {
  const channels=hex.slice(1).match(/../g).map(n=>parseInt(n,16)/255).map(n=>n<=0.04045?n/12.92:((n+0.055)/1.055)**2.4);
  return 0.2126*channels[0]+0.7152*channels[1]+0.0722*channels[2];
}
for(const [name,theme] of Object.entries({light,dark})) test(name+' theme chat, Home and button text maintain WCAG AA contrast',()=>{
  for(const [fg,bg] of [['text','page'],['text','paper'],['text','surface'],['muted','paper'],['muted','surface'],['navy','soft'],
    ['error','paper'],['onAccent','accent'],['heroText','hero'],['onHeroMuted','hero'],['glow','hero']]) {
    const a=luminance(theme[fg]),b=luminance(theme[bg]); const ratio=(Math.max(a,b)+.05)/(Math.min(a,b)+.05);
    assert.ok(ratio>=4.5,fg+' on '+bg+': '+ratio);
  }
});
