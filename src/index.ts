import { requireOptionalNativeModule } from 'expo';
import { PermissionsAndroid, Platform } from 'react-native';

/** A button of your own, such as "Accept". It ends the ring. */
export interface RingButton {
  /** Yours. Comes back in the action and in the event. */
  id: string;
  label: string;
  /** "#RRGGBB" */
  color?: string;
  icon?: 'check' | 'close' | 'call' | 'open' | 'silence';
  /** Also opens the app, at `url` or else at the alert's `url`. */
  opensApp?: boolean;
  url?: string;
  /** Works only after unlocking the phone, so nobody else can press it. */
  unlock?: boolean;
  /**
   * Asks your server first, and rings on until it agrees. Needs `configure({ server })`; without
   * a server the button works at once.
   */
  waitForServer?: boolean;
}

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

  /** At most 2, above Silence and Open. */
  buttons?: RingButton[];
  /** `false` hides Silence. It stays when there would be no other button. */
  showSilence?: boolean;
  /** `false` hides Open. A tap on the notification still opens the app. */
  showOpen?: boolean;
  silenceLabel?: string;
  openLabel?: string;
  /** The words before the timer. */
  waitingLabel?: string;
  /** Shows the time left until `timeoutMs` instead of the time it has waited. */
  countdown?: boolean;
  /** One plain colour instead of shades of `color`. "#RRGGBB" */
  backgroundColor?: string;
  /** Default: black or white, whichever is readable. "#RRGGBB" */
  textColor?: string;
  /** `false`: only a notification, also on a locked phone. */
  fullScreen?: boolean;
  /** `false`: no banner on top of your own app while it is open. It still rings. Default true. */
  bannerInApp?: boolean;
  /** On a locked phone `body` and `details` are hidden. `title` and `label` always show. */
  private?: boolean;
  /** `false` = none. Or your own pattern in ms: wait, vibrate, wait, vibrate... It repeats. */
  vibrate?: boolean | number[];
  /** Starts quietly and gets louder over this time. At most 60 seconds. */
  fadeInMs?: number;
  /** Silence pauses the ring for this long instead of ending it. */
  snoozeMs?: number;
  /** Rings also while `silenceUntil` keeps the phone quiet. */
  ignoreSilence?: boolean;
  /**
   * Rings until one of your `buttons`, `stop` or `timeoutMs` ends it: opening the app does not, the
   * volume comes back when someone turns it down, and Silence is only there with `snoozeMs`, as a
   * pause. Your app must stop it.
   */
  persistent?: boolean;
  /** Your own values. They come back in actions and events. At most 4000 characters as JSON. */
  data?: Record<string, unknown>;
}

/** Every alert field except those that belong to one alert. */
export type AlertDefaults = Omit<Partial<RingAlert>, 'id' | 'startedAt' | 'sentAt' | 'data'>;

export type RingEvent = 'received' | 'ringing' | 'silence' | 'open' | 'timeout' | 'button';

export interface ServerOptions {
  /** Gets every event as a POST with JSON. https only; a development build may use http. */
  url: string;
  /** For example an `Authorization` header with a key of this phone. Kept encrypted. */
  headers?: Record<string, string>;
  /** Only these events. Default: all. */
  events?: RingEvent[];
  /** Also tell the server regularly that this phone still works. At least 15. Default: never. */
  checkInMinutes?: number;
}

export interface RingOptions {
  /** Tell your server what happens, also while the app is closed. `null` = stop that. */
  server?: ServerOptions | null;
  /** Used where an alert or push does not say otherwise. `null` = none. */
  defaults?: AlertDefaults | null;
  /** Ring volume in percent, 1 to 100. `null` = the phone's alarm volume, at least `minVolume`. */
  volume?: number | null;
}

/** An alert that has not ended. */
export interface ActiveAlert extends RingAlert {
  /** False while it is snoozed or the phone is silenced. */
  isRinging: boolean;
  /** While it is snoozed: when it rings again, in ms. */
  snoozedUntil?: number;
}

/** `refused`: your server said that a `waitForServer` button came too late. */
export type RingActionType = 'silence' | 'open' | 'timeout' | 'button' | 'refused';

export interface RingAction {
  id: string;
  action: RingActionType;
  at: number;
  /** The pressed button's id, for `button` and `refused`. */
  button?: string;
  /** What your server answered, for `refused`. */
  message?: string;
  /** The alert's own `data`. */
  data?: Record<string, unknown>;
}

export type PhoneSetting = 'notifications' | 'fullScreen' | 'battery' | 'dnd' | 'autostart' | 'dataSaver' | 'volume';

export interface PhoneStatus {
  notifications: boolean;
  fullScreen: boolean;
  /** False: Android may delay a push while the phone sleeps. */
  batteryUnrestricted: boolean;
  /** The person chose "Restricted" for this app: nothing rings while it is closed. */
  backgroundRestricted: boolean;
  /** Data Saver is on for this app: without Wi-Fi it reaches your server only while it is open. */
  dataSaver: boolean;
  /** Do Not Disturb mutes alarms too: "total silence", or one that does not let alarms through. */
  totalSilence: boolean;
  /**
   * The phone's alarm volume in percent, as its user set it. Never in `problems`, because a ring raises
   * it to `minVolume`. Many phones do not let it go down to 0.
   */
  alarmVolume: number;
  /**
   * A pause and a timeout end on time, also on a sleeping phone. Never in `problems`: only your app
   * knows if it needs that. See the plugin option `exactAlarms`.
   */
  exactAlarms: boolean;
  /** This brand stops closed apps unless the user allows autostart. */
  needsAutostart: boolean;
  /**
   * `openSettings('autostart')` can open the maker's own list. False: the system keeps it to itself,
   * or has none, and the app's own settings page opens instead. Tell the user what to look for there.
   */
  autostartScreen: boolean;
  /**
   * `on` and `off` are read from the phone, which only Xiaomi, Redmi and POCO allow. Elsewhere it is
   * `unknown` until you call `setAutostartConfirmed(true)`, then `confirmed`.
   */
  autostart: 'notNeeded' | 'on' | 'off' | 'unknown' | 'confirmed';
  /** What needs fixing, most important first. Each works with `openSettings`. */
  problems: PhoneSetting[];
  manufacturer: string;
  model: string;
  osVersion: string;
}

export interface Subscription {
  remove(): void;
}

interface NativeRingAlarm {
  configure(options: string): Promise<void>;
  getVolume(): number;
  reset(): Promise<void>;
  checkIn(): Promise<boolean>;
  silence(id: string): Promise<void>;
  silenceUntil(until: number): Promise<void>;
  getSilencedUntil(): number;
  getAlerts(): string;
  setAutostartConfirmed(confirmed: boolean): void;
  ring(alert: string): Promise<boolean>;
  ringAfter(alert: string, delayMs: number): Promise<void>;
  stop(id: string): Promise<void>;
  stopAll(): Promise<void>;
  getRingingIds(): string[];
  takeActions(): string;
  getStatus(): PhoneStatus;
  openSettings(kind: PhoneSetting | 'exactAlarms'): Promise<boolean>;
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

const fail = (text: string): never => {
  throw new Error(`expo-ring-alarm: ${text}`);
};

function checkFields(alert: AlertDefaults) {
  const { buttons = [], vibrate } = alert;
  if (buttons.length > 2) fail('an alert can have at most 2 "buttons".');
  if (buttons.some((b) => !b.id || !b.label)) fail('every button needs an "id" and a "label".');
  if (new Set(buttons.map((b) => b.id)).size !== buttons.length) fail('two buttons have the same "id".');
  if (Array.isArray(vibrate) && !vibrate.every((ms) => ms >= 0)) fail('"vibrate" must be a list of times in ms.');
}

function toJson(alert: RingAlert): string {
  if (!alert.id || !alert.title) fail('"id" and "title" are required.');
  checkFields(alert);
  return JSON.stringify(alert);
}

/**
 * Changes only the settings you name, and keeps them until you change them again. Rejects when
 * `server` is not usable.
 */
export async function configure(options: RingOptions): Promise<void> {
  const { volume, defaults, server } = options;
  if (volume != null && !(volume >= 1 && volume <= 100)) fail('"volume" must be from 1 to 100.');
  if (defaults) checkFields(defaults);
  if (server && !server.url) fail('"server.url" is required.');
  await native?.configure(JSON.stringify({ ...options, ...(volume != null && { volume: Math.round(volume) }) }));
}

/** The volume from `configure`, or `null`. */
export const getVolume = (): number | null => native?.getVolume() || null;

/**
 * For signing out: ends every alert, and forgets the server, its key, waiting events and actions,
 * and the silence. `defaults` and `volume` stay.
 */
export async function reset(): Promise<void> {
  await native?.reset();
}

/** Tells your server now that this phone works. False when that failed or no server is set. */
export async function checkIn(): Promise<boolean> {
  return native ? native.checkIn() : false;
}

/**
 * No sound, vibration or full screen until then (ms or Date), only a quiet notification. What still
 * waits rings afterwards. `0` = ring again now.
 */
export async function silenceUntil(until: number | Date): Promise<void> {
  await native?.silenceUntil(Number(until));
}

/** The same as the Silence button of this alert: a pause with `snoozeMs`, else its end. */
export async function silence(id: string): Promise<void> {
  await native?.silence(id);
}

/** When the silence ends, in ms, or `null` when the phone is not silenced. */
export function getSilencedUntil(): number | null {
  const until = native?.getSilencedUntil() ?? 0;
  return until > Date.now() ? until : null;
}

/** Every alert that has not ended, most urgent first, also snoozed and silenced ones. */
export const getAlerts = (): ActiveAlert[] => JSON.parse(native?.getAlerts() ?? '[]');

export async function stop(id: string): Promise<void> {
  await native?.stop(id);
}

export async function stopAll(): Promise<void> {
  await native?.stopAll();
}

/** What makes a sound now, most urgent first. */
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

/** `denied`: you may ask again. `blocked`: only `openSettings('notifications')` helps now. */
export type NotificationPermission = 'granted' | 'denied' | 'blocked';

const isAllowed = () => getStatus()?.notifications === true;

/**
 * Asks the user to allow notifications, when Android still lets an app ask. The package never asks
 * by itself: call this where it makes sense in your app. `null` when not supported.
 */
export async function requestNotificationPermission(): Promise<NotificationPermission | null> {
  if (!native) return null;
  if (isAllowed()) return 'granted';
  // Older versions do not ask. There, the user switched them off in the settings.
  if (Number(Platform.Version) < 33) return 'blocked';
  const answer = await PermissionsAndroid.request('android.permission.POST_NOTIFICATIONS');
  if (answer === 'denied') return 'denied';
  return isAllowed() ? 'granted' : 'blocked';
}

/** Opens the matching settings screen, or the app's own settings when there is none. */
export async function openSettings(kind: PhoneSetting | 'exactAlarms'): Promise<boolean> {
  return native ? native.openSettings(kind) : false;
}

/**
 * Call this after the user says that autostart is on, on phones that do not let the app look
 * (`autostart: 'unknown'`). It is forgotten after a system update, and when regular check-ins show
 * that the phone stopped the app.
 */
export const setAutostartConfirmed = (confirmed: boolean): void => native?.setAutostartConfirmed(confirmed);
