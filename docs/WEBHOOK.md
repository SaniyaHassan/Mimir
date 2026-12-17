# Webhook proposer (n8n)

Mimir can ask an external service for the day's irrigation depth instead of using only the DSL rules. This is the paper's LLM "Farmer" role. The Java side is finished. The n8n workflow is built by hand and has to follow this contract.

## How Mimir calls it

| Setting | Environment variable | Default |
| --- | --- | --- |
| Webhook URL | `MIMIR_WEBHOOK_URL` | unset, so the DSL is used on its own |
| Bearer token (optional) | `MIMIR_WEBHOOK_TOKEN` | none. If set, it is sent as `Authorization: Bearer <token>` |
| Timeout per call | `MIMIR_WEBHOOK_TIMEOUT_MS` | 15000 |

```powershell
$env:MIMIR_WEBHOOK_URL = "https://<your-n8n-host>/webhook/mimir-farmer"
.\run.ps1 app simulate policies\default.mimir 30 2
```

The webhook receives one call per zone per day (4 zones × 90 days = 360 calls), and the zones run in parallel. With an LLM in the loop, start with something small, like `30 2`.

## Request

`POST`, `Content-Type: application/json`. To print a real example, run `.\run.ps1 app sample-request`:

```json
{"zone":"zone-1","day":40,
 "state":{"soil":132.000,"moisture":0.220,"full":180.000,"wilting":90.000,"demand":5.400,
          "forecast":0.000,"dryness":53.333,"room":48.000,"used":5.400,
          "elapsed":24.000,"stage":"flowering"},
 "dsl_fired":["Half dry, fill it up","Daily top-up"],"dsl_anchors_mm":[48.000,5.400],"dsl_alerts":[]}
```

| Field | Meaning |
| --- | --- |
| `state.soil`, `full`, `wilting` | Root-zone water, field capacity and wilting point, in mm |
| `state.room` | The most water that can be added today, in mm. Anything above it is clamped. |
| `state.dryness` | Share of the plant-available water already used, 0–100 % |
| `state.demand`, `forecast` | Crop water use (ET) over the last 24 h and the rain forecast for the next 24 h (persistence), in mm |
| `state.moisture` | Raw sensor reading. A value outside 0–0.6 means a sensor fault. |
| `dsl_fired`, `dsl_anchors_mm` | What the team's rules suggested. Useful context for the LLM. |

A value that isn't finite is sent as `null`.

## Response

Return HTTP 2xx with a JSON body containing `irrigation_mm`, either as a number or as a numeric string:

```json
{"irrigation_mm": 6.5, "rationale": "Flowering, 53% depleted, no rain expected; top up to stay above stress level."}
```

`rationale` is optional and Mimir ignores it.

## What Mimir does with the reply

- The reply is only an **anchor**. The engine still runs verify/revise (at most 3 rounds), searches candidates around the anchor, simulates 24 h for each, picks one lexicographically, and clamps the result to `[0, room]`. A bad LLM answer can't overwater the field.
- Mimir falls back to the DSL proposal and adds a `webhook ...` alert to that day's event if any of these happen:
  - timeout
  - non-2xx status
  - no `irrigation_mm` in the reply
  - a value that is NaN or infinite
- If a DSL rule asks for `failsafe` (for example "Sensor check"), the webhook is **not called** that day.

## Securing the webhook

The workflow's Webhook node requires a header token, so strangers who find the URL cannot spend your Gemini credits.

1. In n8n, open the **Webhook** node and create a **Header Auth** credential named `Mimir webhook token`. Set Name to `Authorization` and Value to `Bearer <a long random token>`.
2. Give Mimir the same token: `$env:MIMIR_WEBHOOK_TOKEN = "<the same token>"`. Mimir sends it as `Authorization: Bearer <token>`. Never commit the token.
3. The **Check the request** node, right after the webhook, rejects anything that is not a Mimir request: wrong shape, out-of-range numbers, a body over 8 KB. It also strips line breaks from rule titles and caps their length, because titles are written by people and end up inside the prompt. A rejected request ends the run before Gemini is called, and Mimir uses the team's rules for that day.

## Ready-made workflow (Gemini)

`n8n/mimir-farmer.workflow.json` is a working workflow: Webhook → Check the request → Ask Gemini → Check the reply → Respond to Mimir.

1. In n8n: **Workflows → Import from File**, and pick `n8n/mimir-farmer.workflow.json`.
2. Open **Google Gemini Chat Model**, create a credential with a Gemini API key from aistudio.google.com, and, if Google no longer serves `gemini-2.5-flash`, type another model ID into the node, with the `models/` prefix (for example `models/gemini-3-flash-preview`). The node has no model list to pick from. If the model is wrong, nothing breaks: the call fails and Mimir uses the rules for that day.
3. Pin the output of `.\run.ps1 app sample-request` as test data on the Webhook node and run the workflow once.
4. **Activate** the workflow. The production URL is `https://<your-n8n-host>/webhook/mimir-farmer`. The `/webhook-test/` URL only answers while the editor is listening.
5. Run Mimir against it (see above). Days decided with the model's help show `[webhook]` in the event log.

"Check the reply" caps the answer to `[0, room]` and rounds it to 0.1 mm. If the model's text can't be read, it returns an `error` with no `irrigation_mm`, and Mimir uses the team's rules for that day.

## Building it by hand

1. **Webhook** node: method POST, path `mimir-farmer`, Respond set to "Using 'Respond to Webhook' node". To use a token, add Header Auth on `Authorization`.
2. **LLM** node (AI Agent or a chat model): put the `state` and `dsl_*` fields into the prompt. Ask for strict JSON `{"irrigation_mm": number, "rationale": string}` and say the value must lie between 0 and `state.room`.
3. **Code** or **Set** node: parse the model output, and default to `{"irrigation_mm": 0}` if parsing fails. Mimir also tolerates a bad reply.
4. **Respond to Webhook** node: respond with that JSON.

Pin the output of `sample-request` as test data on the Webhook node while you build the workflow.
