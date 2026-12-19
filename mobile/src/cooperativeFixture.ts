import {requireOptionalNativeModule} from 'expo';
import {Platform} from 'react-native';

export type CooperativeMode = 'guide'|'agent';
export type CooperativeResult = {
  outcome:'idle'|'running'|'verified'|'guided'|'cancelled'|'failed';
  verifiedSteps:number;
  mode:CooperativeMode|null;
};
type DeviceFixture = {
  openCooperativeFixture(mode:CooperativeMode):Promise<void>;
  getCooperativeFixtureResult():Promise<CooperativeResult>;
};
const native = Platform.OS==='android' ? requireOptionalNativeModule<DeviceFixture>('ArrowPhoneGuide'):null;

// This fixed-route API never accepts screen text, package names, coordinates or arbitrary actions.
export async function openCooperativeFixture(mode:CooperativeMode):Promise<void> {
  if(!native?.openCooperativeFixture) throw new Error('The cooperative test fixture needs the Android build.');
  if(mode!=='guide' && mode!=='agent') throw new Error('Unknown fixture mode.');
  return native.openCooperativeFixture(mode);
}
export async function getCooperativeFixtureResult():Promise<CooperativeResult>{
  if(!native?.getCooperativeFixtureResult)throw new Error('The cooperative test fixture needs the Android build.');
  return native.getCooperativeFixtureResult();
}
