import {View} from 'react-native';
import { PhoneAgentPanel } from './PhoneAgentPanel';
import { AgentMedia } from './AgentMedia';
import { PhoneCommands } from './PhoneCommands';
import { ReviewedTextShare } from './ReviewedTextShare';
import { PhoneWorkflowPanel } from './PhoneWorkflowPanel';
type Props = {
  control?:boolean; locate?:(y:number)=>void; agent?:boolean; locateAgent?:(y:number)=>void;
  active: boolean;
};

export function HomeWorkspace(props: Props) {
  return <><View onLayout={e=>props.locate?.(e.nativeEvent.layout.y)}><PhoneCommands requested={props.control} active={props.active} /></View><ReviewedTextShare active={props.active} /><View onLayout={e=>props.locateAgent?.(e.nativeEvent.layout.y)}><PhoneAgentPanel active={props.active} requested={props.agent} /></View><AgentMedia active={props.active} /><PhoneWorkflowPanel active={props.active} /></>;
}
