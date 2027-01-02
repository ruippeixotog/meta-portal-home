# User guide

- [What you need](#what-you-need)
- [Install the app](#install-the-app)
- [Send your layout](#send-your-layout)
- [Layout reference](#layout-reference): [top level](#top-level), [sources](#sources), [pages](#pages-and-the-grid), [widgets](#widgets), [icons](#icons)
- [Connect Home Assistant](#connect-home-assistant)
- [Connect Google Calendar](#connect-google-calendar)
- [Stocks](#stocks)
- [Weather](#weather)
- [Directions in London](#directions-in-london)
- [Connect Octopus Energy](#connect-octopus-energy)
- [Settings on the device](#settings-on-the-device)
- [Wake it when somebody comes near](#wake-it-when-somebody-comes-near)
- [Make it the home screen](#make-it-the-home-screen)
- [Themes and the time of day](#themes-and-the-time-of-day)
- [Create a background](#create-a-background)
- [Add a widget or a data source](#add-a-widget-or-a-data-source)
- [Troubleshooting](#troubleshooting)

## What you need

| For | You need |
| --- | --- |
| The device | A Facebook (Meta) Portal running Android 9 or later. The layout is designed for the 1280 × 800 screens of the 10-inch Portal and the Portal Mini |
| Installing | A USB cable, `adb`, and ADB turned on in the Portal's settings. Meta explains how in [Portal development](https://developers.meta.com/horizon/documentation/android-apps/portal-development/) |
| Building | JDK 17 or later, and the Android SDK with platform 35 and build tools 35 |
| Home Assistant (optional) | A server the Portal can reach, and a user to sign in with |
| Google Calendar (optional) | A Google Cloud project with an OAuth client. It is free and takes a few minutes. See [Connect Google Calendar](#connect-google-calendar) |
| Stocks (optional) | Nothing. Prices need no account |
| Directions (optional) | Nothing. They cover London only |
| Octopus Energy (optional) | An API key from your account, in Great Britain. See [Connect Octopus Energy](#connect-octopus-energy) |
| Voice assistant (optional) | A Gemini API key. See [Set up the voice assistant](#set-up-the-voice-assistant) |

## Install the app

1. Create `local.properties` in the project's folder, with the location of your Android SDK:

   ```properties
   sdk.dir=/path/to/android-sdk
   ```

2. Build the app:

   ```sh
   ./gradlew :app:assembleRelease
   ```

3. Connect the Portal over USB, accept the prompt on its screen, and install:

   ```sh
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

4. Open **Home** on the Portal, or start it from the computer:

   ```sh
   adb shell am start -n net.ruippeixotog.metaportalhome/.MainActivity
   ```

The app starts with sample data on every widget, so you can look around before connecting anything.

The release build is signed with your computer's Android debug key. To update from another computer, use the same key, or uninstall the app first. Uninstalling removes the sign-ins and the layout.

## Send your layout

The layout is one YAML file. Copy [config/demo.yaml](../config/demo.yaml) to `private/home.yaml`, delete the `demo: true` line, and edit it. Git ignores the `private/` folder, which matters because the layout can hold keys and a Google client secret.

**Over USB.** Open the app once first, so that its folder exists:

```sh
adb push private/home.yaml /sdcard/Android/data/net.ruippeixotog.metaportalhome/files/dashboard.yaml
```

**From an address.** Enter it in **Settings → Dashboard → Layout address**. The file is read again every minute. The address must be reachable from the Portal without signing in, so keep it on your own network if the file holds a secret.

The address wins when both are set. The screen follows a change by itself, with no restart or rebuild. If the file has a mistake, the last good layout stays and the problem is shown at the bottom left.

## Layout reference

A complete example:

```yaml
theme: auto
background: miramar
idle: {after: 5, night_from: "22:30", night_to: "07:00"}

sources:
  home: {type: homeassistant, name: Home, url: "http://192.168.1.10:8123"}
  calendar: {type: google_calendar, client_id: "…", client_secret: "…"}
  markets: {type: stocks}
  weather: {type: open_meteo, latitude: 51.5, longitude: -0.13}

pages:
  - title: Home
    widgets:
      - {type: clock, at: [0, 0], size: [5, 3]}
      - {type: weather, source: weather, at: [0, 3], size: [5, 5]}
      - {type: calendar, source: calendar, view: agenda, at: [5, 0], size: [4, 5]}
      - {type: light, source: home, entity: light.bedroom, name: Bedroom, at: [9, 0], size: [3, 4]}
      - {type: switch, source: home, entity: switch.heater, name: Heater, icon: heater, power: sensor.heater_power, at: [9, 4], size: [3, 2]}
      - type: sensors
        source: home
        title: Bedroom
        at: [5, 5]
        size: [4, 3]
        items:
          - {entity: sensor.bedroom_temperature, name: Temperature}
          - {entity: sensor.bedroom_humidity, name: Humidity}
      - {type: stocks, source: markets, at: [9, 6], size: [3, 2], symbols: [{symbol: VWRL.L, name: VWRL}, {symbol: META}]}

  - title: Week
    widgets:
      - {type: calendar, source: calendar, view: week, at: [0, 0], size: [12, 8]}
```

Unknown keys are reported as mistakes, which catches typing errors.

### Top level

| Key | Default | Meaning |
| --- | --- | --- |
| `theme` | `auto` | `auto` follows the sun. `light` and `dark` keep one look |
| `background` | `miramar` | `miramar`, `london` or `plain`. A choice made in Settings on the device wins |
| `idle` | See below | The idle clock, what it shows, and night dimming |
| `assistant` | See below | The voice assistant |
| `demo` | `false` | `true` shows sample data everywhere and connects to nothing |
| `sources` | None | Where the data comes from, each under a name of your choice |
| `pages` | Required | The tabs, in order. At least one |

`idle` takes these keys:

| Key | Default | Meaning |
| --- | --- | --- |
| `after` | `5` | Minutes without a touch until the idle clock. `0` turns it off. A choice made in Settings on the device wins |
| `night_from`, `night_to` | `"22:30"`, `"07:00"` | When the idle clock is dimmed and amber. Keep the quotes |
| `weather` | The only `open_meteo` source | Sources for the weather now. The first one that knows it is shown |
| `next_event` | The only `google_calendar` source | Sources for the next event today, which is the earliest among them |
| `now_playing` | The only `spotify` source | Sources for the song playing now. The first one that is playing is shown |

The last three are lists of names from `sources`, such as `next_event: [calendar]`. You can leave each out when a single source fits it. With several, nothing shows in its place until you list them. An empty list, `[]`, always shows nothing. At night the idle clock shows only the time and the date.

`assistant` takes these keys:

| Key | Default | Meaning |
| --- | --- | --- |
| `gemini_key` | None | The Gemini API key. One entered on the device wins |
| `wake_phrases` | `["Hey Portal"]` | What to say to start talking. See [Choose the wake phrases](#choose-the-wake-phrases) |
| `stop_phrases` | `["Thank you", "Thanks", "OK", "Obrigado", "Obrigada"]` | What to say to end a conversation. See [Go on after an answer](#go-on-after-an-answer) |
| `remember` | `5` | Minutes for which a new conversation knows what was said before. `0` makes each start afresh |
| `model` | `gemini-4-live` | The Gemini model that talks. It must be [one for the Live API](https://aistudio.google.com/docs/models) |
| `search_model` | `gemini-live-1` | The Live API model that answers web questions when the key doesn't let `model` search, as on the free tier |
| `approval` | `touch` | How to approve risky actions: `touch` takes only a press on the screen, and `voice` takes a spoken yes too. See [Approve risky actions](#approve-risky-actions) |
| `approval_overrides` | None | The same, for some kinds of device, such as `{lock: touch}` |
| `default_accounts` | None | The source to use for each type of account, when you don't say whose. See [Share it between people](#share-it-between-people) |
| `voice` | `Zephyr` | The voice it speaks with, by its name in Settings. A choice made there wins |
| `accent` | `british` | Its accent in English: `british`, `american`, `australian` or `indian`. A choice made in Settings on the device wins |

### Sources

Widgets refer to a source by the name you give it. You can have several of the same type, such as two homes. Several calendar or Spotify accounts need a different `name` each, such as whose they are.

| `type` | Keys |
| --- | --- |
| `homeassistant` | `url` (required), the address without a path, such as `http://192.168.1.10:8123`. `name`, shown on the sign-in cards. `clean_twice`, for a [vacuum](#set-up-a-vacuum) that can go over the floor twice |
| `google_calendar` | `client_id` and `client_secret`, from [Google Cloud](#connect-google-calendar). `name` |
| `stocks` | `name` |
| `open_meteo` | `latitude` and `longitude` (required), in degrees. South and west are negative. `name` |
| `tfl` | `home` and `places`, for [directions in London](#directions-in-london). `name` |
| `octopus` | Either `api_key`, from your Octopus account, or `tariff`, the code of a tariff to show the prices of. `account`, the account's number, if the key opens several. `name`. See [Connect Octopus Energy](#connect-octopus-energy) |
| `youtube` | `api_key` (required), from [Google Cloud](#connect-youtube). `screens`, the `media_player` entities of the TVs to play on. `max_volume`, for [TVs that are too loud](#connect-youtube). `name` |
| `spotify` | `client_id`, from [Spotify](#connect-spotify). `speaker`, where music starts when nothing has played yet. `max_volume`, for [speakers that are too loud](#connect-spotify). `phone_page`, to [sign in with a phone](#connect-spotify). `name` |

### Pages and the grid

| Key | Default | Meaning |
| --- | --- | --- |
| `title` | Required | The name of the tab |
| `grid` | `{columns: 12, rows: 8}` | The page's grid, from 1 to 24 each way |
| `widgets` | Required | The widgets on the page |

Every widget has a place on the grid:

- `at: [column, row]` is its top left cell, counted from 0.
- `size: [columns, rows]` is how many cells it covers.

Widgets must fit on the grid and cannot overlap. For a scenic background, a clock of `[5, 3]` at `[0, 0]` leaves the landmark in view.

### Widgets

All of them need `at` and `size`, and all but the clock need `source`. Where `name` is optional, Home Assistant's own name is used.

| `type` | Shows | Keys |
| --- | --- | --- |
| `clock` | The time and date | None |
| `weather` | The weather now, by the hour and by the day | `name` (`Weather` by default) |
| `light` | A light. Drag along its longest side to dim, press the bulb to switch, press the tile for warmth and colour | `entity` (required), `name` |
| `switch` | Anything that turns on and off, such as a `switch`, `input_boolean` or `fan` | `entity` (required), `name`, `icon`, `power` (a power sensor shown under the name) |
| `sensors` | One or more `sensor` or `binary_sensor` readings, with the last day's history if there is room | `title` (required), `items` (required, each with `entity` and an optional `name`) |
| `climate` | A thermostat, with its target temperature | `entity` (required), `name` |
| `media` | A TV or speaker | `entity` (required), `name` |
| `vacuum` | A robot vacuum, with buttons to start, pause and send it back to its dock. Press the tile to pick rooms on its map | `entity` (required), `name`, `map` (an `image` of your home), `battery` (a battery sensor shown under the name). See [Set up a vacuum](#set-up-a-vacuum) |
| `action` | A button that runs a scene, script or button | `entity` (required), `name`, `icon` |
| `energy_rates` | Half-hourly electricity prices, with the cheapest two hours | `title` (`Electricity` by default), `limits`. See below |
| `calendar` | Google Calendar events | `view`, `calendars`. See below |
| `stocks` | Prices and the day's change | `symbols` (required, each with `symbol` and an optional `name`), `title` (`Markets` by default) |
| `directions` | How long it takes to get from home to the source's places by public transport, and the lines to take | `places`: the names of those to show, in order. All of them by default. See [Directions in London](#directions-in-london) |
| `videos` | The YouTube video on one of your TVs, with controls, and a search. Larger sizes add the videos you played last | None |
| `music` | What is playing on Spotify, with controls. Larger sizes add the speaker and a bigger cover. With nothing playing, what you played last | None |

`calendar` has three views: `today` (the default), `agenda` for the next seven days in one list, and `week` for a column per day, which suits a whole page. Where seven columns don't fit, the week scrolls sideways. `calendars` gives the calendars one widget starts with, by their exact names. The sliders icon on the widget changes them on the device. An event in several of them is listed once, with the colours of them all.

`energy_rates` colours each half hour by its price in pence per kWh: red above `high`, yellow above `medium`, purple at 0 or below, and green for the rest. To change the limits, add `limits: {medium: 20, high: 30}`, which shows the defaults. Its source is an [`octopus`](#connect-octopus-energy) one. It can also be a Home Assistant with the Octopus Energy integration: then add `today` (required) and `tomorrow`, the integration's day-rates `event` entities.

![A page of lights, sensors, a thermostat, switches and actions, with sample data](images/rooms.jpg)

Press a widget to see its details. The clock and `action` buttons have none.

### Icons

`switch` and `action` accept: `desk`, `computer`, `heater`, `water`, `movie`, `night`, `morning`, `fan`, `coffee`, `tree`, `tv`, `plug`, `vacuum`, `home`, `away`.

## Connect Home Assistant

1. Add a `homeassistant` source with the server's address. Use the address on your local network if the Portal is at home, since it keeps working when the internet is down.
2. Find the entity names in Home Assistant, under **Settings → Devices & services → Entities**, and use them in your widgets.
3. Press **Sign in** on any of the source's widgets and enter your username and password. If the user has two-factor sign-in, the code is asked for next.

The password goes only to Home Assistant and is not kept. The app stores a token, encrypted with a key held by the device. You can remove the access from your profile in Home Assistant.

Consider a separate, non-administrator user for the dashboard, as anyone near it can use it.

`https` needs a certificate that Android trusts, such as one from Let's Encrypt. A self-signed certificate is refused.

### Set up a vacuum

Any vacuum in Home Assistant can be started, paused, stopped and sent back to its dock. To clean single rooms, tell Home Assistant which area each one is:

1. In Home Assistant, create an area for every room the vacuum cleans, under **Settings → Areas, labels & zones**.
2. Open the vacuum's entity, press the cog, and choose **Map vacuum segments to areas**. It is there only for vacuums that can clean by area.
3. Give the widget the vacuum's map, if its integration has one:

   ```yaml
   {type: vacuum, source: home, entity: vacuum.robot, map: image.robot_map, battery: sensor.robot_battery, at: [0, 0], size: [3, 3]}
   ```

You can pick rooms on a map whose image has these attributes. Any other map is only a picture, with a button for each room beside it.

| Attribute | Meaning |
| --- | --- |
| `width`, `height` | The size of the image, in pixels |
| `regions` | A list with the `room_id`, `name`, `point` (where the name goes) and `outline` (a list of corners) of each room. Points are `[x, y]`, in pixels. `room_id` is the vacuum's ID for the room, as Home Assistant's segments have it |

If the vacuum has a switch to go over everything twice, name it in the source. The widget then shows it, and the voice assistant can use it:

```yaml
sources:
  home:
    type: homeassistant
    url: "http://192.168.1.10:8123"
    clean_twice: {vacuum.robot: switch.robot_clean_twice}
```

## Connect Google Calendar

Google requires every app to be registered, so each person who builds this app needs a client of their own.

### 1. Create the project

The simplest way is [Personal mode](https://console.cloud.google.com/auth/overview/personal), which works only for the account that creates it. Sign in with the account whose calendar you want, create a project, and pick **Desktop app** when asked for the application type.

If you use an existing project whose audience is **External**, publish it to **In production** under **Audience**. While it is in **Testing**, sign-ins expire after seven days.

### 2. Turn on the Calendar API

Open the [Google Calendar API](https://console.cloud.google.com/apis/library/calendar-json.googleapis.com), check that your project is selected at the top, and press **Enable**.

### 3. Create the client

Under [Clients](https://console.cloud.google.com/auth/clients), create a client. Its type decides how you sign in:

| Client type | Sign-in |
| --- | --- |
| **TVs and Limited Input devices** (recommended) | The Portal shows a QR code and a short code, and you finish on your phone. Google's documentation leaves Calendar out of what this type can access, but it worked when tested in December 2026 |
| **Desktop app** | Opens Google's page in the Portal's browser. Use this if the first type is refused |

Save the client ID and secret when they are shown, since Google shows the secret only once.

### 4. Add it to the layout

```yaml
sources:
  calendar: {type: google_calendar, client_id: "….apps.googleusercontent.com", client_secret: "…"}
```

Send the layout, press the **Google Calendar** card and follow the screen. The app asks only to read your calendars.

### 5. Choose the calendars

Press the sliders icon on a calendar widget. Each widget has its own list, which starts with the calendars ticked in Google Calendar, or those the layout names for that widget. Your choices apply to this device only. The idle clock considers the events that any widget of its calendar sources shows, or those of the calendars ticked in Google Calendar if a source has no widget. Birthdays are listed separately, although Google keeps them in the main calendar.

Events are read every 30 seconds. Invitations you declined are left out.

## Stocks

Symbols are those of [Yahoo Finance](https://finance.yahoo.com). Outside the United States they end with the exchange:

| Exchange | Example |
| --- | --- |
| United States | `META` |
| London | `VWRL.L` |
| Amsterdam | `VWRL.AS` |
| Frankfurt (Xetra) | `VWCE.DE` |
| Lisbon | `EDP.LS` |

Prices are read every minute and can be delayed by the exchange. London prices given in pence are shown in pounds. The service is unofficial and could change without notice.

## Weather

Forecasts come from [Open-Meteo](https://open-meteo.com), which needs no account and is free for non-commercial use. Give an `open_meteo` source the place's coordinates. Two decimals are enough, and the app sends them to Open-Meteo with each request:

```yaml
sources:
  weather: {type: open_meteo, latitude: 51.5, longitude: -0.13}
```

The forecast is read every 15 minutes, in °C and km/h. A day's icon shows the most severe weather expected in it, so a day with a little drizzle shows rain.

## Directions in London

Journeys by Tube, train, tram, bus and river come from [Transport for London](https://tfl.gov.uk/info-for/open-data-users/), which needs no account. Say where home is, and the places you often go to:

```yaml
sources:
  transport:
    type: tfl
    home: "10 Example Street, E15 1AZ"
    places: {Work: "Bank", Gym: "51.5074, -0.0993"}
```

| Key | Default | Meaning |
| --- | --- | --- |
| `home` | The **Home** zone of the first Home Assistant | Where journeys start |
| `places` | None | Places by the names you call them. The `directions` widget needs at least one |

Each place is a station, a postcode, an address, or a latitude and longitude. An address is most reliable with its postcode.

- **The widget** shows the best way to each place if you leave now, read again every two minutes. That is the one that arrives first, counting 10 minutes more for each change. A triangle means that a line has a problem, which the steps explain. Press a place for other ways, including those with the fewest changes, every step, and the way home. **Search for a place**, on widgets with room for it, finds the way to anywhere else in London.
- **In the calendar**, an event with a location has a **Directions** button. It finds the way to be there by the start, and the way home from the end.
- **The [voice assistant](#set-up-the-voice-assistant)** answers questions such as "How long does it take to get to work?" and "How do I get from the Tate Modern to Paddington?", and shows the steps. Ask for another way to get the next best one.

If the layout has several `tfl` sources, the calendar and the assistant use the first.

Places other than stations are looked up in [OpenStreetMap](https://www.openstreetmap.org/copyright), by postcode if there is one. Where you travel from and to goes to Transport for London. The names you look up go to both, and postcodes only to OpenStreetMap. Under the title, the directions say which address was found, so check it when a location is vague, such as "Room 2".

## Connect Octopus Energy

This works with Octopus Energy in Great Britain. In your account on their website, find **API access** under your personal details, create a key, and add it to the layout:

```yaml
sources:
  octopus: {type: octopus, api_key: "…"}
```

The app finds your account, meters and tariff by itself, and follows a change of tariff within six hours. Use it in an `energy_rates` widget. Prices are read every 15 minutes. On Agile Octopus, tomorrow's appear in the afternoon, when Octopus publishes them.

The [voice assistant](#set-up-the-voice-assistant) can then also tell you about:

- What you used and what it cost, for electricity, gas and export, on any days in the past. Meter readings arrive the day after
- Your balance, tariffs, regular payment, last bill and Octopoints
- The power in use now, if you have an Octopus Home Mini
- Coming Saving Sessions. Joining them is done in the Octopus app. These come from an API that Octopus doesn't document, so they could stop working
- When the local grid will be greenest

Costs are worked out from the readings and the tariff's prices, so a bill can differ slightly. Tariffs with separate day and night meters, such as Economy 7, have no prices.

The key can also change things in your account, although the app only reads. Keep it private, and remember that anyone who talks to the Portal can ask about the account.

To show prices without a key, give the code of a tariff. The last letter is the region, such as `C` for London:

```yaml
sources:
  octopus: {type: octopus, tariff: E-1R-AGILE-24-10-01-C}
```

## Connect YouTube

Search for videos on the Portal and play them on a TV, in the TV's own YouTube app. The TV needs Google Cast, such as a Chromecast or a Google TV, and has to be in Home Assistant.

1. In Home Assistant, add the [Google Cast](https://www.home-assistant.io/integrations/cast) integration, if your TV isn't there already.
2. In [Google Cloud](https://console.cloud.google.com/projectcreate), create a project, and turn on the [YouTube Data API](https://console.cloud.google.com/apis/library/youtube.googleapis.com) for it.
3. Under [Credentials](https://console.cloud.google.com/apis/credentials), create an API key. Restrict it to the YouTube Data API.
4. Add the key and your TVs to the layout, and a `videos` widget:

   ```yaml
   sources:
     home: {type: homeassistant, url: "http://192.168.1.10:8123"}
     youtube: {type: youtube, api_key: "…", screens: [media_player.living_room_tv]}
   ```

The TVs belong to the first Home Assistant in the layout. Videos play on the one used last, and at first on the first one listed. Press the widget to choose another, move through the video or change the volume.

The [voice assistant](#set-up-the-voice-assistant) can do the same: "Play a carbonara recipe on the living room TV", "Pause the video", "Skip forward 30 seconds", "Stop the video".

If a TV is too loud, set the highest volume it may have in `max_volume`, from 1 to 100, as in `max_volume: {media_player.living_room_tv: 20}`. In the widget, and for the assistant's video controls, that becomes the TV's 100%. Its remote, other apps, and Home Assistant's own controls, such as a `media` widget, can still go above it.

Google allows 100 searches a day with a key, whether typed or asked for. Playing something again doesn't need a search.

The app uses YouTube API Services, so by using it you agree to [YouTube's terms](https://www.youtube.com/t/terms). What you search for goes to Google with your key, under [Google's privacy policy](https://policies.google.com/privacy). The app reads nothing from your YouTube account. It keeps the videos you played last only in the Portal's memory, until it restarts or the layout changes.

## Connect Spotify

You need Spotify Premium and an app registered with Spotify, which is free.

1. In [Spotify's developer dashboard](https://developer.spotify.com/dashboard), create an app. Choose **Web API**, and add this redirect URI exactly:

   ```
   http://127.0.0.1:48125/callback
   ```

2. Copy its client ID into the layout, and add a `music` widget. The client secret isn't needed.

   ```yaml
   sources:
     spotify: {type: spotify, client_id: "…", speaker: "Living room"}
   ```

3. Press **Sign in** on the widget and enter your email. Spotify asks for this again every six months. The Google, Facebook and Apple buttons don't work there, but a phone can use them.

To sign in by scanning a code with your phone, put a copy of [sign-in.html](sign-in.html) on a website of yours that uses `https`, such as GitHub Pages. Add its full address to the app's redirect URIs, and to the source as `phone_page`. The phone must be on the same network as the Portal.

Press the widget to choose a speaker, change the volume, or start something you played lately, a top artist, a podcast you follow or a playlist. Songs, artists and playlists start shuffled, and albums in order. The shuffle button, next to the other controls, changes that for what is playing. Spotify doesn't list every speaker: if one is missing, play something on it once from the Spotify app.

If a speaker is too loud, set the highest volume it may have in `max_volume`, from 1 to 100. On the Portal, that becomes the speaker's 100%, and the − and + buttons still move it by 1. Other apps can still go above it.

```yaml
sources:
  spotify: {type: spotify, client_id: "…", max_volume: {Living room: 20}}
```

## Set up the voice assistant

Say **"Hey Portal"** and ask, in any language Gemini speaks. The answer is spoken and written on the screen. You can then [ask something else](#go-on-after-an-answer) without repeating the phrase.

1. Create a key in [Google AI Studio](https://aistudio.google.com/apikey).
2. Press the microphone at the bottom right and type the key, or put it at the top level of the layout file:

   ```yaml
   assistant: {gemini_key: "…"}
   ```

3. Turn on **"Hey Portal"** in **Settings → Voice assistant**, and allow the microphone. Without this, the assistant works only from the microphone button.

It can tell you about the house, the weather, your calendar, your stocks, your energy, where you are and [how to get around London](#directions-in-london). It can play [YouTube videos on a TV](#connect-youtube), and it searches the web for the rest. It can't change your calendar or play music.

A key without billing is free, with [limits](https://aistudio.google.com/docs/rate-limits) that Google sets. Web searches run out first, and the assistant tells you when they do.

### Let it use more of Home Assistant

At first the assistant knows only the devices on the dashboard. To add others, and lists such as the shopping list:

1. In Home Assistant, go to **Settings → Devices & services → Add integration** and add **Model Context Protocol Server**.
2. Under **Settings → Voice assistants → Expose**, choose what it may use.

Lights, switches, media, heating and lists change at once. Anything else, such as locks, covers, alarms and scripts, needs [your approval](#approve-risky-actions).

### Clean with the vacuum

Ask for what you want, such as "vacuum the bedroom and the hallway twice", "pause the vacuum" or "send it back". This works without a vacuum on the dashboard, for every one that Home Assistant exposes to voice assistants. It knows the rooms by the names of their areas. Rooms and cleaning twice need [some setup](#set-up-a-vacuum).

### Approve risky actions

The assistant asks whether to go ahead, and the screen shows **Yes** and **No**. Without an answer, nothing is done. You can always say no aloud, but by default only a press on the screen approves.

To approve aloud too, change it in the layout file. Overrides are for the kinds of device that should differ, by their names in Home Assistant:

```yaml
assistant:
  gemini_key: "…"
  approval: voice
  approval_overrides: {lock: touch, cover: touch}
```

With `voice`, anyone the Portal can hear can say yes, including through an open window or door. A script or scene can open a door too, so add `script` and `scene` to the overrides if any of yours does. When the assistant can't tell what kind of device an action is for, it needs a press if the default or any override is `touch`.

### Share it between people

Add a source for each person's Google Calendar, named after them, and [sign in](#connect-google-calendar) to each:

```yaml
assistant:
  gemini_key: "…"
  default_accounts: {google_calendar: rui_calendar}

sources:
  rui_calendar: {type: google_calendar, name: Rui, client_id: "…", client_secret: "…"}
  ana_calendar: {type: google_calendar, name: Ana, client_id: "…", client_secret: "…"}
```

The assistant goes by what you say, as it doesn't recognise voices:

| You say | Calendar it reads |
| --- | --- |
| "What does Ana have tomorrow?" | Ana's |
| "What do we have tomorrow?" | Everyone's |
| "What's on tomorrow?" | The default. Without one, everyone's |
| "What's on my calendar?" | It asks whose, unless you've said who you are in this conversation |

Anyone who talks to the Portal can ask about any of the accounts.

### Choose its voice

Under **Settings → Voice assistant → Voice**, press any of Gemini's 30 voices to hear it, then **Save** to use it. Under **English accent**, pressing an accent chooses it and plays it. A change starts with the next conversation.

Each sample is a short phrase that Gemini says, and counts towards the key's limits like any conversation. The microphone isn't used for it.

The accent is for English only. The assistant answers other languages as they are spoken in the Portal's time zone, or as you speak them.

To set both in the layout file:

```yaml
assistant: {gemini_key: "…", voice: Sulafat, accent: british}
```

### Choose the wake phrases

```yaml
assistant: {gemini_key: "…", wake_phrases: ["Hey Portal", "Good morning house"]}
```

Use English phrases of two to four words, whatever language you speak afterwards. Unusual words cause fewer false starts. Settings names any word the app can't recognise.

### Go on after an answer

Your question ends after about a second of silence, so you can pause briefly in the middle of it.

The assistant listens for five seconds after each answer, and you can talk over it, except in the first second and a half of an answer. It is told to respond only to what is meant for it, and to ignore people talking to each other. It can still get this wrong, for example when you ask somebody else to turn off a light.

To be sure that it never answers by mistake, turn off **Settings → Voice assistant → Keep listening after an answer**. It then needs the wake phrase or the microphone button each time, except to answer something it asked you. You can say the wake phrase while it speaks to ask something else.

Either way, it knows what was said in the last five minutes, so "And tomorrow?" works after the wake phrase too. This is kept only in the Portal's memory, and goes to Google with the next conversation. Change how long with `remember`.

To end a conversation, say a stop phrase. These can be in any language:

```yaml
assistant: {gemini_key: "…", stop_phrases: ["Thank you", "Obrigado", "That's all"]}
```

A stop phrase counts only as a whole sentence, so "OK, and tomorrow?" goes on. It doesn't count when the assistant has asked you something, as "OK" may be your answer.

### What leaves the Portal

The wake phrase is recognised on the Portal. What the Portal hears from then until the panel closes goes to Google, even when it isn't meant for the assistant. With **Keep listening after an answer** off, this stops when the answer starts, unless the assistant asks something. Along with it go what was said in the last few minutes, and the names and states of your devices and any calendar events, weather, stocks, electricity prices, directions, videos or home location the answer needs. Google may use it [to improve its products](https://aistudio.google.com/docs/terms), unless the key has billing or you are in the European Economic Area, Switzerland or the United Kingdom.

## Settings on the device

Press the gear at the bottom right.

![The settings screen](images/settings.jpg)

The sections are on the left. Under each name is its current state, in red when something needs your attention.

| Section | Setting | What it does |
| --- | --- | --- |
| Appearance | Background | Overrides the layout's `background` on this device |
| | Time of day | **Auto** follows the sun. Any other choice keeps that look, including light or dark cards, until you change it |
| | Size | Makes everything smaller or larger. The Portal Mini starts on **Large** |
| Accounts | Each source that needs a sign-in | Shows its state, with **Sign in** and **Sign out** |
| Voice assistant | "Hey Portal" | Turns listening for the wake phrase on and off. It appears once there is a key |
| | Keep listening after an answer | Lets you ask something else without the wake phrase. See [Go on after an answer](#go-on-after-an-answer) |
| | Voice, English accent | How the assistant sounds. See [Choose its voice](#choose-its-voice) |
| | Gemini key | Takes the key, or removes it. See [Set up the voice assistant](#set-up-the-voice-assistant) |
| Sleep | Show the clock after | How long without a touch until the idle clock, or never. Overrides `idle.after` in the layout on this device |
| | Wake when somebody comes near | Shows the dashboard in place of the clock while somebody is near. See [Wake it when somebody comes near](#wake-it-when-somebody-comes-near) |
| | Distance | What counts as near, from 0.5 to 5 metres |
| Protected mode | Lock while everybody is out | Locks the dashboard while nobody is home. See [Lock it while everybody is out](#lock-it-while-everybody-is-out) |
| | PIN, Lock after, People | What opens it, how soon it locks, and who lives in the house |
| Dashboard | Home app | Makes the dashboard the Portal's home screen. See [Make it the home screen](#make-it-the-home-screen) |
| | Layout address | Where to read the layout from. Leave it empty to use the file sent over USB |

These choices, the sign-ins, the PIN and the calendars you picked stay on the device and are not written to the YAML file.

## Lock it while everybody is out

Protected mode shows only the clock and the weather while nobody who lives in the house is home. The voice assistant stops too. A PIN opens the dashboard, and it opens by itself when somebody comes home.

It follows the people in the layout's first Home Assistant:

1. In Home Assistant, open **Settings → People** and add each person who lives in the house, with their phone as the device to track. The phone needs the Home Assistant app, with location allowed **Always**.
2. Check that each phone can reach Home Assistant from outside the house. Otherwise it can't report that it left.
3. On the Portal, open **Settings → Protected mode** and turn on **Lock while everybody is out**. Choose a PIN of 4 to 8 digits.
4. Under **People**, turn on everybody who lives in the house. Anybody left out is locked out when they are alone.

| Situation | What happens |
| --- | --- |
| Everybody has been away for the time in **Lock after** | The dashboard locks |
| Somebody comes home | It opens at once. Phones can take a few minutes to report it |
| The PIN is entered | It opens until nobody touches it for the time in **Settings → Sleep → Show the clock after**, or 5 minutes when that is **Never** |
| Someone can't be located, or Home Assistant can't be reached | It stays as it was, locked or not |
| The PIN is wrong 5 times | The keys rest for 30 seconds, then twice as long after each wrong PIN, up to 15 minutes. Coming home ends this |

While protected mode is on, changing its settings needs the PIN. If you forget it, clear the app's data, which also removes the sign-ins and the settings:

```sh
adb shell pm clear net.ruippeixotog.metaportalhome
```

This keeps guests out of the dashboard, but does not secure the Portal. People can still leave the dashboard for Meta's own screens, and calls can still appear over it.

## Wake it when somebody comes near

The dashboard can take the place of the idle clock when somebody comes near, and stay while they do. It is off until you turn it on.

The Portal's own software finds people with its camera, and writes where they are to the system log. The dashboard reads only that. It never uses the camera itself, and keeps and sends nothing.

1. Open the camera's cover, and leave it open.
2. With the Portal connected over USB, allow the dashboard to read the system log:

   ```sh
   adb shell pm grant net.ruippeixotog.metaportalhome android.permission.READ_LOGS
   ```

3. Turn on **Settings → Sleep → Wake when somebody comes near**. If something is missing, the screen shows what to do next: restart the dashboard, or turn on **Enable AI logging** in the Portal's camera settings. That screen has many other options, which are best left alone. It saves when you leave it.
4. Set the **Distance**, then step back. The blue dot on the slider shows where the Portal sees you, and the text below it says whether that wakes the dashboard.

| Situation | What happens |
| --- | --- |
| Somebody comes near | The dashboard shows as soon as the Portal recognises a person, usually about 5 seconds after they come into view |
| They stay | It stays, without a touch |
| They leave | The clock returns after the time in **Show the clock after** |
| It is night, from `idle.night_from` to `idle.night_to` | The dimmed clock stays until it is touched |
| The dashboard is locked | It stays locked, and the PIN is still needed |

- Distances are estimates, worked out as the Portal's own software does, from how large a head looks and how wide the camera sees. While a head is out of the picture, the width of the body stands in for it. They assume an adult's head, so children seem farther away. A Portal that looks up or down at people also changes them. Trust the blue dot over the number.
- People the camera sees poorly, as in a dark room, may not wake it.
- While the cover is open, the Portal's software looks for people all the time, whether or not this is on. On a 10-inch Portal it keeps about two of the eight processor cores busy.
- The permission lets the dashboard read the logs of every app, although it reads only these records. To take it back, use `pm revoke` in place of `pm grant`.
- With AI logging on, the system log fills sooner, so it goes back less far when you look for a problem.

## Make it the home screen

Turn on **Settings → Dashboard → Home app**, choose **Home** in Android's question and press **Set as default**. The dashboard then takes the place of the Portal's home screen, so it opens when the Portal starts and whenever you go home. Wait about 15 seconds before you restart or unplug the Portal, because Android does not save the choice at once.

While it is on, a grid button next to the gear opens Meta's home screen, with your other apps. If the Portal's screensaver shows, tap it. Going home from there brings the dashboard back.

To undo it, turn the switch off. Meta's home screen returns at once, and the dashboard stays installed as a normal app.

- The Portal stays awake while the dashboard is on the screen. The idle clock takes over after a while, and is dimmed at night.
- This is not a lock. People can still leave the dashboard, and calls can still appear over it. Android's full kiosk mode needs a device without accounts, and a Portal has Meta's own.
- Avoid **Don't ask again** in Android's question. Android remembers it until the app is uninstalled or its data is cleared, both of which remove your sign-ins. The switch can then still turn this off, but not on. To turn it on, press the switch once and then run:

  ```sh
  adb shell cmd role add-role-holder android.app.role.HOME net.ruippeixotog.metaportalhome
  ```

## Themes and the time of day

With `theme: auto`, the sun's height decides the look: sunrise, day, golden hour, sunset, dusk and night, with a short dawn. Colours blend from one to the next. Text and cards turn dark shortly before sunset, and light around sunrise.

The house's location comes from the **Home** zone of the first Home Assistant source, and the sun's position is worked out on the device. Until the location is known, the screen is light from 08:00 to 18:00.

| Miramar at sunset | London by day |
| --- | --- |
| ![The Senhor da Pedra chapel on the beach at sunset](images/miramar-sunset.jpg) | ![The Elizabeth Tower and Westminster Bridge by day](images/london-day.jpg) |

## Create a background

This needs a little Kotlin and a rebuild. The files are in `app/src/main/kotlin/net/ruippeixotog/metaportalhome/ui/backgrounds/`, except for `Config.kt`, which is in `core/`.

**1. Name it.** Add an entry to `Background` in [Config.kt](../core/src/main/kotlin/net/ruippeixotog/metaportalhome/core/Config.kt). The text in `@SerialName` is what people write in the YAML:

```kotlin
@SerialName("porto") PORTO,
```

**2. Draw it.** Create `Porto.kt`. A background is a function from the sun and a width in pixels to a picture. [Sketch.kt](../app/src/main/kotlin/net/ruippeixotog/metaportalhome/ui/backgrounds/Sketch.kt) has the parts that scenes share:

- `Phases` holds the colours for seven times of day and blends between them.
- `Shades` is one set of colours. `sky`, `glow`, `glint`, `lamp` and `stars` are used by the shared parts, and `tones` are your scene's own.
- `Sketch` has tools for drawing: `sky`, `glow`, `fill`, `line`, `rect`, `circle`, `shape` and `shine`.

```kotlin
// Tones: hills, river.
private val PHASES = Phases(
    night = Shades(listOf(0xFF0A1120, 0xFF122038, 0xFF22384F), 0x305A7C9C, 0xFFB9CBE0, 1f, 1f, listOf(0xFF1B2430, 0xFF16283A)),
    dawn = Shades(…), sunrise = Shades(…), day = Shades(…),
    golden = Shades(…), sunset = Shades(…), dusk = Shades(…),
)

fun porto(sun: Sun, width: Int): Bitmap = draw(width) { Porto(it, PHASES.at(sun), sun).draw() }

private class Porto(canvas: Canvas, s: Shades, sun: Sun) : Sketch(canvas, s, sun) {
    fun draw() {
        sky(horizon = 260f)
        fill(below { x -> 230f + 20 * sin(x / 140f) }, s.tones[0].toInt())
        rect(0f, 300f, W, H, s.tones[1].toInt())
    }
}
```

**3. List it.** Add a line to `Background.scene` in [Scene.kt](../app/src/main/kotlin/net/ruippeixotog/metaportalhome/ui/backgrounds/Scene.kt). The build fails until you do:

```kotlin
Background.PORTO -> Scene("Porto", ::porto)
```

The settings entry, its preview, and the changes through the day follow from that line. Use **Settings → Appearance → Time of day** to check each phase, then go back to **Auto**.

What makes a scene work behind the widgets:

- A scene is 1280 × 800, whatever the size of the picture.
- With a clock at the top left, the gap around `x` 410–540 and `y` 0–290 is not covered. Put the landmark there. Everything else is seen faintly through the cards.
- `night`, `dawn`, `sunset` and `dusk` have light text over them, so keep them dark. `sunrise`, `day` and `golden` have dark text, so keep them light.
- Keep what lies behind the date, around `x` 30–340 and `y` 230–260, quiet.
- `random` always starts from the same number, so a scene looks the same each time it is drawn.

A photo works too: skip `Phases`, and have your function return a scaled bitmap chosen by `sun.height`, `sun.rising` and `sun.dark`. Use one you have the right to share.

The colours of cards and text are the two palettes in [Theme.kt](../app/src/main/kotlin/net/ruippeixotog/metaportalhome/ui/Theme.kt), shared by all backgrounds. The [design guide](design.md) says what each is for.

## Add a widget or a data source

`core/` holds the YAML format and the data sources, and knows nothing about drawing. `app/` draws them.

- **A widget:** follow the steps on `Widget` in [Widget.kt](../app/src/main/kotlin/net/ruippeixotog/metaportalhome/ui/widgets/Widget.kt), and the [design guide](design.md).
- **A source:** follow the steps on `Source` in [Source.kt](../core/src/main/kotlin/net/ruippeixotog/metaportalhome/core/sources/Source.kt).
- **Something the assistant can do:** follow the steps on `AssistantTools` in [AssistantTools.kt](../app/src/main/kotlin/net/ruippeixotog/metaportalhome/AssistantTools.kt).

Format the code with `./gradlew ktfmtFormat`. Run the tests with `./gradlew :core:test`. They also check the complete examples in this guide.

## Troubleshooting

| Problem | What to check |
| --- | --- |
| "Layout not updated" at the bottom left | The message names the line or widget. The last good layout stays until the file is corrected |
| `adb push` says the folder doesn't exist | Open the app once, then try again |
| "Can’t be reached, trying again" | Open the Home Assistant address in the Portal's own browser. A name that only works over a VPN won't work unless the Portal is on it |
| A widget shows `—` | The entity's name is wrong, or it is unavailable in Home Assistant. For electricity prices, check the Octopus key or tariff |
| Google sign-in works but no events appear | The Calendar API may not be enabled in the client's project, or no calendar is turned on under the widget's sliders icon |
| "Hey Portal" does nothing | The microphone at the bottom right is crossed out when the app isn't listening. Check the switch in **Settings → Voice assistant**. Background noise and distance make the phrase harder to recognise, so try the microphone button too |
| "Gemini doesn’t offer the layout’s model" | Correct `model` under `assistant` in the layout |
| "Gemini’s limit is used up for now" | The key's free limit was reached. Wait, or turn on billing for its project |
| It doesn't wake when somebody comes near | Look at **Settings → Sleep**, which names what is missing. At night only a touch wakes it |
| Directions go to the wrong place | Give the address with its postcode, or coordinates |
| Google asks for a sign-in every week | The project is still in **Testing**. Publish it to **In production** |
| The sunrise and sunset times are wrong | Check the location of the **Home** zone in Home Assistant, and the Portal's time zone |
