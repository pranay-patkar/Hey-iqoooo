export type RefreshRate = 60 | 90 | 120 | 144;

export type ExecutionTier =
  | 'tier1_standard_api'
  | 'tier2_shizuku_binder'
  | 'tier3_accessibility_tap';

export type RoutePath = 'local_edge' | 'cloud_planner' | 'hybrid_chain';

export interface NotificationMessage {
  id: string;
  sender: string;
  app: string;
  text: string;
  reply?: string;
  timestamp: string;
}

export interface DeviceState {
  foregroundApp: string;
  isGameActive: boolean;
  monsterMode: boolean;
  dndEnabled: boolean;
  wifiEnabled: boolean;
  brightness: number;
  refreshRate: RefreshRate;
  batteryTempC: number;
  batteryPercent: number;
  isCharging: boolean;
  bypassCharging: boolean;
  backgroundSyncCapped: boolean;
  ramTrimmedMb: number;
  shizukuAuthorized: boolean;
  accessibilityEnabled: boolean;
  alarmTime: string | null;
  lastPillToast: string;
  messages: NotificationMessage[];
}

export interface ExecutionStep {
  id: string;
  stage: string;
  detail: string;
  latencyMs: number;
  layer: 'edge' | 'cloud' | 'accessibility' | 'vision' | 'hardware';
  tier?: ExecutionTier;
  xmlNode?: string;
}

export interface CommandResult {
  id: string;
  command: string;
  route: RoutePath;
  totalLatencyMs: number;
  offlineCapable: boolean;
  pillSummary: string;
  steps: ExecutionStep[];
  nextState: DeviceState;
  timestamp: string;
}

export interface ThermalEvent {
  id: string;
  timestamp: string;
  tempC: number;
  charging: boolean;
  status: 'nominal' | 'mitigating' | 'critical';
  actionsTaken: string[];
  refreshRateAfter: RefreshRate;
}

export interface ThermalEvaluation {
  status: 'nominal' | 'mitigating' | 'critical';
  actionsTaken: string[];
  pillAlert: string | null;
  nextState: DeviceState;
}

export interface RawRecordedAction {
  id: string;
  appPackage: string;
  appName: string;
  actionType: 'tap' | 'copy' | 'type' | 'send';
  label: string;
  resourceId: string;
  rawX: number;
  rawY: number;
  inputText?: string;
}

export interface CompiledMacroStep {
  id: string;
  appPackage: string;
  appName: string;
  actionType: 'tap' | 'copy' | 'type' | 'send';
  selector: string;
  fallbackText: string;
  inputText?: string;
  coordsStripped: boolean;
}

export interface SavedMacro {
  id: string;
  name: string;
  voiceTrigger: string;
  steps: CompiledMacroStep[];
  createdAt: string;
  runCount: number;
  healedCount: number;
}

export interface MacroReplayTrace {
  macroId: string;
  macroName: string;
  usedCloudVision: boolean;
  totalLatencyMs: number;
  updatedMacro: SavedMacro;
  steps: ExecutionStep[];
  summary: string;
}
