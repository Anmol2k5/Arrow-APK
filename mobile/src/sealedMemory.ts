import {AESEncryptionKey,AESKeySize,AESSealedData,aesEncryptAsync,aesDecryptAsync} from 'expo-crypto';
import {backupPayload,readBackupPayload,validEnvelope} from './memoryBackupCore';
import type {MemoryCards} from './assistantLocalDataCore';
export async function sealMemory(cards:MemoryCards){
  const key=await AESEncryptionKey.generate(AESKeySize.AES256);
  const sealed=await aesEncryptAsync(new TextEncoder().encode(backupPayload(cards)),key);
  const envelope=await sealed.combined('base64');
  if(!validEnvelope(envelope))throw Error('Could not create backup.');
  return {envelope,key:await key.encoded('hex')};
}
export async function openMemory(envelope:string,hex:string){
  if(!validEnvelope(envelope)||!/^[A-Fa-f0-9]{64}$/.test(hex))throw Error('Check the recovery key.');
  const key=await AESEncryptionKey.import(hex,'hex');
  const bytes=await aesDecryptAsync(AESSealedData.fromCombined(envelope),key);
  return readBackupPayload(new TextDecoder('utf-8',{fatal:true}).decode(bytes));
}
