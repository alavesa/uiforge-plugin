# In-game editor

`/uiforge edit <id>` opens a screen or HUD for editing inside the game: the document is rendered exactly as players
see it, with an overlay (rulers with ticks every grid step, optional grid, selection outline, status line), and the
cursor engine provides the pointer. Property panels and the toolbar are Paper Dialogs. `/uiforge edit new <screen|hud> <id>`
creates an empty document.

## Controls

| Input | Action |
|-------|--------|
| move the mouse | move the cursor |
| left click on an element | select it (status line shows id, x, y, size, z) |
| left click on the selected element | **pick it up**; it follows the cursor (snapped to the grid) |
| left click while carrying | **place** it |
| left click on empty space | deselect |
| right click | properties Dialog of the element under the cursor (or the screen settings when nothing is there) |
| scroll | resize the selected button / step the image scale / change z of other elements; sneak for 1 px steps |
| Q (drop key, `keys.shortcut`) | toolbar Dialog: add image/text/button, duplicate, delete, undo, redo, layer up/down, snap, grid, properties, screen settings, save, discard, web editor link |
| F (swap key, `keys.close`) | exit; asks to save when there are unsaved changes |

There is no drag: the protocol has no mouse-release event (docs/CURSOR.md), so moving is pick-up / place.

## Property panel

Dialog inputs map one-to-one to YAML keys: id, anchor (dropdown), x, y, z (sliders), per type image/scale/opacity/
tint, text/colour/shadow/align, button width/height/label/hover and pressed images/permission, visible-if, locked.
Button actions are edited as one line: `type:argument; type:argument` with types `command`, `console`
(run-as-console), `open` (open-screen), `close`, `sound` (`sound:minecraft:ui.button.click@1.4` for a pitch),
`message`. Editing actions needs `uiforge.edit.actions`.

Every change is validated against the schema before it is applied; a change that would produce an invalid document
is rejected and the reason shown in the status line.

## Undo, autosave, locks

- Undo/redo keeps the last 50 document states.
- The working copy is written to `screens/.autosave/<id>.yml` every `editor.autosave-seconds` while dirty and when the
  editor is interrupted (quit, teleport, failsafe). Opening the document again recovers it and marks the document dirty.
- Saving validates, rotates `.backups/` (`editor.backups` copies) and writes atomically; the project reloads and every
  viewer sees the new version.
- A document is locked while someone edits it, in game or in the web editor (`editor.lock-timeout-minutes`). The
  other editor is told who holds it.

## Permissions

| Node | Allows |
|------|--------|
| `uiforge.edit` | enter the editor, move and resize, change properties, save |
| `uiforge.edit.create` | add and duplicate elements, create documents |
| `uiforge.edit.delete` | delete elements |
| `uiforge.edit.actions` | edit button actions (commands) |
| `uiforge.admin` | includes all of the above |

HUD documents are edited on the boss bar carrier (top-anchored) so positions and sizes are identical; the real carrier
is used once saved.
