export type SelectionOwner={scope:boolean;relay:unknown;history:unknown;draft:string};
/** Identity predicates only: nothing from a relay or a file can approve loading or sending. */
export function currentSelection(marker:number,sequence:number,before:SelectionOwner,current:SelectionOwner):boolean {
  return marker===sequence && before.scope && current.scope && before.relay===current.relay &&
    before.history===current.history && before.draft===current.draft;
}
