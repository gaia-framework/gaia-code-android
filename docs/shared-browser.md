# Browser on Android

Open an interactive task and choose **+ → Browser**. On a tablet, the page opens next to the conversation. On a phone, switch between **Task** and **Browser**. The browser card in the conversation reopens the current view. **Live app** remains available separately for the debugger.

## Opening a page

| Destination | What opens |
| --- | --- |
| Workspace preview | A saved page from the task, initially `index.html`. Wait for the turn to finish with a review and save edits before opening a new snapshot. Existing browsers and other destinations remain available during a turn. |
| Private browser | A URL on a site approved by the server. Use an approved site shortcut or enter its full URL. |
| Connected Chrome or computer | A view shared by the connected device. Confirm before opening. Check the visible page for personal information before sharing it with the agent. |

The server decides which destinations and actions are available. The app only offers Browser if the paired server advertises browser sessions and review access for the selected interactive target. It never requests a second set of credentials or opens a local Android WebView.

## Share tabs that are already open in desktop Chrome

Sharing sends sites, tab titles, screenshots, controls and page text, including off-screen text, to GAIA Code. Your model may receive this data and it may be saved with the run. Avoid sharing sensitive pages.

- **Store release** — In **Open browser** on your phone or tablet, tap **Install Chrome extension** and choose **Copy Chrome Web Store link**. Send the link to your paired Mac or Windows PC. Open it in the Chrome profile with your tabs, choose **Add to Chrome** and review the permissions before confirming. No extension is needed on Android.
- **Local development** — Choose **Copy developer guide link** in a client configured for unpacked setup, or open the [Windows and macOS developer guide](https://github.com/gaia-framework/gaia-framework/blob/413b960c8723cb9c3c40e20ddd937c4664029bed/apps/local-agent/docs/chrome.md#install-a-development-build) on your paired computer.

[GAIA Code · Connect from chat](https://chromewebstore.google.com/detail/gdmfihlgaffpcdicfglppceflbikpmhg) is unlisted. Use the direct link in desktop Chrome. The [desktop bridge](https://github.com/gaia-framework/gaia-framework/blob/413b960c8723cb9c3c40e20ddd937c4664029bed/apps/local-agent/docs/chrome.md#check-register-or-update) must allow the ID of the installed extension. An unpacked copy can have a different ID.

The app uses the GAIA listing by default. Set the Gradle property or environment variable `GAIA_CODE_CHROME_EXTENSION_ID` to override it at build time. The Gradle property takes precedence. Use `-PGAIA_CODE_CHROME_EXTENSION_ID=unpacked` for local setup. An override must contain exactly 32 lowercase letters from a through p to enable the Store action. Other values show local setup.

### Build the extension locally

From the root of a trusted GAIA Framework checkout on your desktop, use Node.js 24 and run `yarn install --immutable`. Choose one build.

- **Chat and toolbar sharing** — Run `node apps/local-agent/browser/native/prepare.ts <new-directory>`. Substitute a new permanent folder outside the checkout and load that folder in Chrome.
- **Toolbar sharing only** — Run `yarn workspace @gaia-framework/local-agent-app browser:build`. Load `apps/local-agent/dist/browser/extension`. Chrome needs the compiled output. Rebuild and reload the extension after source changes.

In `chrome://extensions`, enable **Developer mode**, choose **Load unpacked** and select the generated folder. Configure the server and desktop bridge using the extension ID shown by Chrome. [Check and register the native host](https://github.com/gaia-framework/gaia-framework/blob/413b960c8723cb9c3c40e20ddd937c4664029bed/apps/local-agent/docs/chrome.md#check-register-or-update) with `node apps/local-agent/browser/native/register.mts <bridge-config> --check` first, then omit `--check` to register. Keep the folder and checkout in place. Both the server and desktop bridge must permit the site.

### Choose a tab in chat

If your server supports it, enable **Connect from chat** in the Chrome extension on your paired desktop. Start a new task or send a direct follow-up when the task is idle. Chrome can stay in the background. You do not need to click the toolbar button.

| What you want | Example request |
| --- | --- |
| An existing tab on a site | `Use my open YouTube tab and summarize it` |
| Tab with a specific title | `Use my "Field notes" tab and read the heading` |
| Active tab in the last focused Chrome window | `Check my active Chrome tab` |
| List eligible tabs | `List my open Chrome tabs` |
| Let the agent choose | `Search my open Chrome tabs for the supplies page and select it` |

**Choosing one tab** keeps matching on your desktop. If more than one tab matches, GAIA stops and you can retry with a more specific quoted title. Once approved, the agent can control that tab for one turn. Review the page for sensitive information first. Use toolbar sharing to choose several tabs manually.

**Listing or searching tabs** requires [tab discovery](https://github.com/gaia-framework/gaia-framework/blob/413b960c8723cb9c3c40e20ddd937c4664029bed/apps/local-agent/docs/chrome.md#connect-from-a-task-message) and shares eligible tab titles and site names with the model. A list request alone does not grant control of any tab.

You can also start a message with `@chrome youtube.com`, `@chrome "Field notes"`, `@chrome active` or `@chrome tabs` followed by your instructions.

The desktop extension controls website permissions for every paired client. New setups ask before using an unapproved site. **Allow once** authorizes this request. **Allow for this site** remembers the exact origin on that Chrome profile. **Allow for all sites** also allows future tab lists without prompting, within the desktop and server policies. Manage saved sites in the extension options. A prompt for the tab directory covers titles and sites only.

### Share tabs manually

1. For the store or chat build, enable **Toolbar sharing** in **Chrome access**. Click the GAIA Code extension on each tab you want to share from one approved site in the same window. Use only the tabs needed for the task. Sharing one tab does not share other tabs in its Chrome group.
2. On Android, tap **Refresh destinations**, then select the desktop, **Connect** and **Connect now**. This retrieves the shared view. Check **Browser tabs** before using **Give control**. Switching here does not bring Chrome to the foreground.
3. **Stop browser** ends the entire share and leaves the tabs open on the computer. The app removes the expired entry. To use a new selection, share the tabs from Chrome again and refresh on Android.

## Working together

- Tap to click. Swipe to scroll. Tap an input on the page, then open the keyboard to send text or a special key. Avoid entering passwords or other sensitive data.
- Tap the address to navigate where supported. Use the tab button to select, open or close tabs. **Browser options** also contains activity, navigation, **Fit to pane** and **Pause view**. On short screens more controls move into this menu.
- With connected Chrome, the tab picker only switches between tabs explicitly shared from the same site. You cannot create or close Chrome tabs here. Giving control covers the whole shared group, even in the background. If the group changes, check the tabs again before sharing.
- For a wide desktop tab, choose **Browser options → Zoom in**. Swipes pan the enlarged image locally. Choose **Fit page** to return to normal and resume sending scroll gestures to the page. This does not resize the shared browser.
- You start in control when opening a destination manually. **Give control** requires confirmation. The agent can interact with the tabs when you send your next instruction. Screenshots and page content may go to your model and be saved with the run. **Take over** returns input to you. Chrome can keep sharing the tab in the background until you stop sharing it in Chrome.
- **Pause view** suspends local updates. The agent can continue working. **Take over** and **Stop browser** remain available while paused. Switching workspace tabs or leaving the app releases the displayed frame and stops polling. Reopening the Browser tab checks the current state.
- Closing the workspace tab hides the view. **Stop browser** ends the shared browser after confirmation and leaves the coding task running.

When a vision-capable model takes a screenshot of a saved project, open **Task** to review the latest workspace capture and revision. Stopping the browser preserves the capture until your next prompt. Chrome and private-site screenshots stay out of this section but can still be saved with the model run.

## Recovery

A control change or expired session triggers a fresh read or rediscovery. Each action identifies the view and its control version. If the network drops after an action, refresh and inspect the page before deciding whether to repeat it. The client never automatically resends input. Denied access clears the captured page.
