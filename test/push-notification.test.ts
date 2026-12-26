import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

const calls: [string, unknown][] = [];
vi.mock("@wefterjs/core", async (original) => ({
  ...(await original<typeof import("@wefterjs/core")>()),
  definePlugin: (_name: string, methods: Record<string, unknown>) =>
    Object.fromEntries(
      Object.keys(methods).map((method) => [
        method,
        async (options: unknown) => {
          calls.push([method, options]);
          return { provider: "fcm", target: "abc" };
        },
      ]),
    ),
}));

const { Push } = await import("../src/index.js");

describe("Push", () => {
  beforeEach(() => void calls.splice(0));
  afterEach(() => vi.clearAllMocks());

  it("registers, showing messages while the app is open unless told otherwise", async () => {
    expect(await Push.register()).toEqual({ provider: "fcm", target: "abc" });
    await Push.register({ foreground: "silent" });
    await Push.unregister();
    expect(calls).toEqual([
      ["register", { foreground: "show" }],
      ["register", { foreground: "silent" }],
      ["unregister", undefined],
    ]);
  });

  it("refuses an unknown foreground option", async () => {
    await expect(Push.register({ foreground: "none" as "show" })).rejects.toMatchObject({ code: "INVALID_FOREGROUND" });
    expect(calls).toEqual([]);
  });
});
