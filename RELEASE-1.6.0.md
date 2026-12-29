# USB DAC Volume 1.6.0 (9)

- USB plug and speaker icon, including notification and themed variants. Same application ID and preferences.
- When Android reports no battery exemption, a tappable amber warning appears below the title in both modes. Automatic setup remains limited to on-demand monitoring; dismissing the dialog does not disarm monitoring.
- Drag the grip at the bend of the gain graph, or use its −/+ buttons for one percentage point. The chart spans 0–100% volume; the threshold stops at 99% so full volume can always reach the ceiling. The separate boost slider is gone.
- No change to audio processing, volume memory, service behavior or permissions. The direct battery exemption request still carries the BatteryLife Play distribution warning.

Phone check: verify the launcher icon and notification, confirm the warning stays hidden when exempt, and drag to 67% with the output volume low. Reopen and confirm the threshold and USB preset. Robolectric previews are simulated, not hardware measurements.
