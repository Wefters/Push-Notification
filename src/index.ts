/**
 * Push messages: gives this phone an address your server can send to, through Apple's push service on iOS and
 * Firebase Cloud Messaging on Android, and hands over messages that arrive while the app is open.
 *
 * Asking the user, taps and buttons belong to `@wefterjs/notifications`, for push messages too.
 */

import { definePlugin, registerHook, WefterBridgeError, type WefterErrorCode } from "@wefterjs/core";

/** Where your server sends messages for this phone. */
export interface PushTarget {
  /** Whose service `target` belongs to: Apple's on iOS, Firebase on Android. */
  provider: "apns" | "fcm";
  /** An APNs device token, or a Firebase installation ID. It has no fixed length. */
  target: string;
  /** iOS: which of Apple's servers accepts it. Apps from Xcode use `sandbox`; TestFlight and the store `production`. */
  environment?: "sandbox" | "production";
}

/** Options of {@link Push.register}. */
export interface PushOptions {
  /** While the app is open: `show` messages (the default), or be `silent` and only call `onPushMessage`. */
  foreground?: "show" | "silent";
}

/** A message that arrived while the app was open. */
export interface PushMessage {
  title: string;
  body: string;
  /** Your server's own values. On Android, plain Firebase `data` values are always text. */
  data: Record<string, unknown>;
  link?: string;
  /** Whether it is a message without text, which the user never sees. */
  silent: boolean;
}

/** Returned by event listeners; `remove()` stops listening. */
export interface Subscription {
  remove(): void;
}

/** Native methods of the plugin. */
const native = definePlugin<{
  register: (options: { foreground: string }) => Promise<PushTarget>;
  unregister: () => Promise<unknown>;
}>("push-notification", { register: true, unregister: true });

/** The Push plugin. */
export const Push = {
  /**
   * Turns push on and returns this phone's address. Call it at every start and send the result to your server, as
   * the address can change; later calls are quick. It shows no prompt: without the user's permission, only silent
   * messages arrive.
   */
  async register(options: PushOptions = {}): Promise<PushTarget> {
    const foreground = options.foreground ?? "show";
    if (foreground !== "show" && foreground !== "silent") {
      throw new WefterBridgeError("INVALID_FOREGROUND" as WefterErrorCode, '"foreground" is "show" or "silent".');
    }
    return native.register({ foreground });
  },

  /** Turns push off, such as at sign-out. Tell your server to forget the address too. */
  async unregister(): Promise<void> {
    await native.unregister();
  },
};

/** Calls `callback` when the phone's address changed by itself. Replace the old one on your server. */
export function onPushTarget(callback: (target: PushTarget) => void): Subscription {
  return registerHook("push-notification:target", callback as (data: unknown) => void);
}

/** Calls `callback` when a message arrives while the app is open. */
export function onPushMessage(callback: (message: PushMessage) => void): Subscription {
  return registerHook("push-notification:message", callback as (data: unknown) => void);
}
