# Tabulis

This project is vibe-coded: the code was written with AI (Claude Code).

An Android app for [BookStack](https://www.bookstackapp.com) wikis: read, search and write
your pages, also offline. It talks to any BookStack through its API and looks like the
server it is connected to.

![Home, a page and the Markdown editor](docs/screenshots.png)

## Features

- **Any BookStack**, several at once: add servers with an API token and switch between them.
- **The server's own look**: colours, name and logo come from the BookStack it shows.
- **Offline**: every page is kept on the device, images too; search works without a connection.
- **Writing offline**: edits, new pages, chapters, books and shelves wait and go out when the
  server is back. When someone changed the same page meanwhile, both edits are merged, or yours
  is kept as a copy.
- **Both editors**: Markdown with preview for Markdown pages, a rich text editor for the others.
  Images can be added in both.
- **Everything around a page**: tags, attachments (also uploading), comments with replies, page
  contents, previous and next page, moving to another book or chapter, export as PDF or Markdown.
- **BookStack's search** when online, including its search syntax.
- **All BookStack languages**: texts BookStack has come from its own translations, the app's own
  texts were translated by AI.

## Installation

Build the APK with JDK 17 or newer and the Android SDK (compileSdk 36):

```bash
./gradlew assembleRelease
```

Install `app/build/outputs/apk/release/app-release.apk` on a phone with Android 8 or newer.

## Connecting a server

| What | Where |
|---|---|
| Server address | The BookStack URL, for example `https://wiki.example.org` |
| Token ID and secret | In BookStack under *My Account*, *Access & Security*, *API Tokens* |

The user's role needs the permission *Access system API*. That works with every login method,
SSO included, because the app only uses the token. BookStack allows 180 API calls a minute by
default (`API_REQUESTS_PER_MIN`); the first sync of a large wiki takes a few minutes for that
reason.
