import { expect, test } from "@playwright/test";

test("standalone editor loads, adds an element and exports", async ({ page }) => {
  // The editor asks for ids through window.prompt; answer it.
  page.on("dialog", (d) => void d.accept("e2e_screen"));
  await page.goto("/");
  await expect(page.getByRole("status")).toContainText("Standalone");
  await page.getByRole("button", { name: "New screen" }).click();
  await expect(page.getByRole("tab", { name: /e2e_screen/ })).toBeVisible();
  await page.getByRole("button", { name: "Add text" }).click();
  await expect(page.getByRole("listbox", { name: "Layers" })).toContainText("text");
  await page.getByRole("button", { name: "Undo" }).click();
  await expect(page.getByRole("listbox", { name: "Layers" })).not.toContainText("text");
  await page.getByRole("button", { name: "Redo" }).click();
  await expect(page.getByRole("listbox", { name: "Layers" })).toContainText("text");
  const download = page.waitForEvent("download");
  await page.getByRole("button", { name: "Download project" }).click();
  expect((await download).suggestedFilename()).toContain("uiforge");
});
