// Android's wake service releases AudioRecord before issuing one short-lived ticket.
// Unknown native states are not permission to start a second microphone owner.
type Status={available:boolean;state:string};
export async function claimVoiceMic(args:{
  status:()=>Promise<Status>;consume:()=>Promise<boolean>;check:()=>void;pause:()=>Promise<void>;
}):Promise<'foreground'|'keyword'|'stopped'> {
  const {check}=args;check();
  let status=await args.status();check();
  if(!status.available)return 'foreground';
  const active=['starting','interrupted','listening','detected'];
  for(let count=0;count<=360;count++){
    const claim=await args.consume();check();if(claim)return 'keyword';
    if(status.state==='detected')return 'stopped'; // expired/consumed by another view
    if(!active.includes(status.state))return count===0 && ['off','error','paused'].includes(status.state)?'foreground':'stopped';
    await args.pause();check();
    status=await args.status();check();if(!status.available)return 'stopped';
  }
  return 'stopped';
}
