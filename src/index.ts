import { requireOptionalNativeModule } from 'expo';

export interface RingAlert {
  /** Yours. Ringing the same id again updates it; `stop(id)` ends it. */
  id: string;
  title: string;
  body?: string;
  /** Small tag above the title, such as "New order". */
  label?: string;
  /** Extra lines on the full screen, such as a name and an amount. */
  details?: string[];
  /** File name from the plugin's `sounds`, without its extension. */
  sound?: string;
  /** "#RRGGBB" */
  color?: string;
  /** With several alerts, the highest rings first. Default 0. */
  priority?: number;
  /** Deep link into this app for the Open button. Without it the app just opens. */
  url?: string;
  /** When it began, in ms. Shown as waiting time. Default: now. */
  startedAt?: number;
  /** Stops by itself after this long. Default 10 minutes. 0 = never. */
  timeoutMs?: number;
  /** Server time in ms. Set it on pushes, so a late "ring" cannot undo a newer "stop". */
  sentAt?: number;
}

export type RingActionType = 'silence' | 'open' | 'timeout';

export interface RingAction {
  id: string;
  action: RingActionType;
  at: number;
}

export type PhoneSetting = 'notifications' | 'fullScreen' | 'battery' | 'dnd' | 'autostart';

export interface PhoneStatus {
  notifications: boolean;
  fullScreen: boolean;
  /** False: Android may delay a push while the phone sleeps. */
  batteryUnrestricted: boolean;
  /** "Do not disturb: total silence" is on. It mutes alarms too. */
  totalSilence: boolean;
  /** This brand stops closed apps unless the user allows autostart. Android cannot tell if it is on. */
  needsAutostart: boolean;
}

export interface Subscription {
  remove(): void;
}

interface NativeRingAlarm {
  ring(alert: string): Promise<boolean>;
  ringAfter(alert: string, delayMs: number): Promise<void>;
  stop(id: string): Promise<void>;
  stopAll(): Promise<void>;
  getRingingIds(): string[];
  takeActions(): string;
  getStatus(): PhoneStatus;
  openSettings(kind: PhoneSetting): Promise<boolean>;
  addListener(event: 'onChange', listener: () => void): Subscription;
}

const native = requireOptionalNativeModule<NativeRingAlarm>('RingAlarm');

/** False on iOS, web and Expo Go. Every function is then safe to call and does nothing. */
export const isSupported = native !== null;

/** Rings until it is stopped, silenced, opened or timed out. False when it did not start. */
export async function ring(alert: RingAlert): Promise<boolean> {
  return native ? native.ring(toJson(alert)) : false;
}

/**
 * Rings after a few seconds, so you can lock the phone and see the full screen. For trying things
 * out, not for scheduling: it is lost when Android ends the app.
 */
export async function ringAfter(alert: RingAlert, delayMs: number): Promise<void> {
  await native?.ringAfter(toJson(alert), delayMs);
}

function toJson(alert: RingAlert): string {
  if (!alert.id || !alert.title) throw new Error('expo-ring-alarm: "id" and "title" are required.');
  return JSON.stringify(alert);
}

export async function stop(id: string): Promise<void> {
  await native?.stop(id);
}

export async function stopAll(): Promise<void> {
  await native?.stopAll();
}

/** Most urgent first. */
export const getRingingIds = (): string[] => native?.getRingingIds() ?? [];

/**
 * What the user did on the alarm screen or notification, oldest first. Includes actions taken
 * while your app was closed. Each action is returned once.
 */
export const takeActions = (): RingAction[] => JSON.parse(native?.takeActions() ?? '[]');

/** Called when the ringing list changes or an action was taken. */
export function addChangeListener(listener: () => void): Subscription {
  return native?.addListener('onChange', listener) ?? { remove() {} };
}

/** The phone settings that decide whether an alert is heard. `null` when not supported. */
export const getStatus = (): PhoneStatus | null => native?.getStatus() ?? null;

/** Opens the matching settings screen, or the app's own settings when there is none. */
export async function openSettings(kind: PhoneSetting): Promise<boolean> {
  return native ? native.openSettings(kind) : false;
}
