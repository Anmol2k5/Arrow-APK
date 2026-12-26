// A native bridge may consume a receipt and resolve its JS promise after the
// user cancels or leaves. This local generation is not an authorization token;
// native one-use scope remains mandatory. It only prevents stale navigation.
export function createAssistantHandoffGate(){
  let generation=0;
  function invalidate(){return ++generation;}
  // A manual navigation choice revokes the pending asynchronous handoff before
  // React commits a route change; an already opened document has its own owner.
  function manualNavigation<T>(dispatch: () => T): T {
    invalidate();
    return dispatch();
  }
  return {
    manualNavigation,
    capture:()=>generation,
    invalidate,
    owns:(ticket:number,foreground:boolean)=>foreground&&Number.isSafeInteger(ticket)&&ticket===generation,
  };
}
