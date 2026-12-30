# Turning on Google Drive

Copying to Google Drive is built, but Google refuses sign-ins until the owner registers the app. This takes about
ten minutes, needs a Google account, and has to be done once. No key or password goes into the code.

Without it, "Export", "Save to" can already put a photo in Drive, as long as the Google Drive app is on the phone.

## Steps

1. Open the [Google Cloud console](https://console.cloud.google.com/) and create a project, for example `de-cam`.
2. Under "APIs & Services", "Library", find **Google Drive API** and press "Enable".
3. Open "Google Auth Platform" and fill in "Branding": the app's name, and an email address that users will see.
   Choose "External" as the audience.
4. Under "Data access", add the scope `https://www.googleapis.com/auth/drive.file`. It only covers files that de-cam made.
5. Under "Clients", create a client of the type **Android** with:

   | Field | Value |
   | --- | --- |
   | Package name | `io.github.yada912.decam.preview` |
   | SHA-1 fingerprint | `4A:9E:AC:D3:BE:F7:B9:62:2E:57:AB:19:72:FE:98:26:47:29:88:74` |

6. Under "Audience", either add your own address as a test user or press "Publish app". While the app is in "Testing",
   only listed people can sign in, at most 100, and each has to sign in again after seven days.

Then open de-cam, Settings, "Where photos are saved", "Sign in to Google Drive". No new download is needed.

These values are for the app from the download page. A build from Android Studio has the package name
`io.github.yada912.decam.debug` and the fingerprint of your own computer, which
`./gradlew :app:signingReport` shows. It needs a client of its own.

## Before many people use it

Downloads are signed with a [public test key](DECISIONS.md), so anyone could build an app that Google takes for de-cam. It could not
reach anyone's Drive without that person signing in to it, but it would carry de-cam's name. A private key, and a new
client for it, should come before wide use.
