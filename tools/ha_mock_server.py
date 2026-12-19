#!/usr/bin/env python3
"""
Lokaler, abhaengigkeitsfreier Home-Assistant-REST-API-Mock fuer MeterPulse Pre-Release-QA.

Start (Standard: 127.0.0.1:8123 fuer `adb reverse tcp:8123 tcp:8123`):
    python tools/ha_mock_server.py
    python tools/ha_mock_server.py --port 8123 --token meterpulse-test-token

QA-Helfer-Endpunkte (ohne Auth, GET oder POST):
    /mock/bump     -> plausible Delta-Erhoehung fuer einen weiteren Sync-Durchlauf
    /mock/outlier  -> extremer Sprung oberhalb der MeterPulse-Plausibilitaetsgrenzen (IMPLAUSIBLE_JUMP)
    /mock/reset    -> Zuruecksetzen aller Sensoren auf die Ausgangswerte
    Optional jeweils mit `?entity_id=sensor.<id>` fuer einen einzelnen Sensor.
"""
from __future__ import annotations

import argparse
import copy
import hmac
import json
import sys
import threading
from datetime import datetime, timezone
from decimal import Decimal
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any
from urllib.parse import parse_qs, urlparse


DEFAULT_HOST = "127.0.0.1"
DEFAULT_PORT = 8123
DEFAULT_TOKEN = "meterpulse-test-token"  # >= 16 Zeichen (HomeAssistantLimits.MIN_TOKEN_LENGTH)


def utc_now_iso() -> str:
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat()


def format_decimal(value: Decimal) -> str:
    normalized = format(value.quantize(Decimal("0.001")), "f")
    if "." in normalized:
        normalized = normalized.rstrip("0").rstrip(".")
    return normalized or "0"


def build_initial_states() -> dict[str, dict[str, Any]]:
    now = utc_now_iso()
    return {
        "sensor.nordgrid_electricity_total": {
            "entity_id": "sensor.nordgrid_electricity_total",
            "state": "18245.5",
            "attributes": {
                "friendly_name": "Electricity Total (Demo)",
                "unit_of_measurement": "kWh",
                "device_class": "energy",
                "state_class": "total_increasing",
            },
            "last_changed": now,
            "last_updated": now,
        },
        "sensor.nordheat_district_total": {
            "entity_id": "sensor.nordheat_district_total",
            "state": "40318.0",
            "attributes": {
                "friendly_name": "District Heating Total (Demo)",
                "unit_of_measurement": "kWh",
                "device_class": "energy",
                "state_class": "total_increasing",
            },
            "last_changed": now,
            "last_updated": now,
        },
        "sensor.demo_gas_meter": {
            "entity_id": "sensor.demo_gas_meter",
            "state": "1428.75",
            "attributes": {
                "friendly_name": "Gas Meter (Demo)",
                "unit_of_measurement": "m³",
                "device_class": "gas",
                "state_class": "total_increasing",
            },
            "last_changed": now,
            "last_updated": now,
        },
        "sensor.aquanord_cold_water_total": {
            "entity_id": "sensor.aquanord_cold_water_total",
            "state": "531.4",
            "attributes": {
                "friendly_name": "Cold Water Total (Demo)",
                "unit_of_measurement": "m³",
                "device_class": "water",
                "state_class": "total_increasing",
            },
            "last_changed": now,
            "last_updated": now,
        },
        "sensor.demo_pv_feed_in_total": {
            "entity_id": "sensor.demo_pv_feed_in_total",
            "state": "6412.3",
            "attributes": {
                "friendly_name": "PV Feed-In Total (Demo)",
                "unit_of_measurement": "kWh",
                "device_class": "energy",
                "state_class": "total_increasing",
            },
            "last_changed": now,
            "last_updated": now,
        },
        "sensor.demo_unavailable_sensor": {
            "entity_id": "sensor.demo_unavailable_sensor",
            "state": "unavailable",
            "attributes": {
                "friendly_name": "Offline Sensor (Edge Case)",
                "unit_of_measurement": "kWh",
                "device_class": "energy",
                # Pflicht fuer HomeAssistantSensorParser, damit der Sensor im Picker erscheint
                # und beim Sync gezielt HaSkippedReason.UNAVAILABLE ausloest:
                "state_class": "total_increasing",
            },
            "last_changed": now,
            "last_updated": now,
        },
        "sensor.demo_current_power_w": {
            "entity_id": "sensor.demo_current_power_w",
            "state": "420",
            "attributes": {
                "friendly_name": "Current Power (Ignored by Parser)",
                "unit_of_measurement": "W",
                "device_class": "power",
                "state_class": "measurement",
            },
            "last_changed": now,
            "last_updated": now,
        },
    }


BUMP_DELTAS: dict[str, Decimal] = {
    "sensor.nordgrid_electricity_total": Decimal("12.5"),
    "sensor.nordheat_district_total": Decimal("25.0"),
    "sensor.demo_gas_meter": Decimal("4.5"),
    "sensor.aquanord_cold_water_total": Decimal("1.2"),
    "sensor.demo_pv_feed_in_total": Decimal("18.4"),
}

# Extremsprunge deutlich oberhalb von PlausibilityConfig.maxPlausibleDaily*
# (Strom/PV > 250 kWh/Tag, Waerme > 400 kWh/Tag, Gas > 100 m³/Tag, Wasser > 20 m³/Tag),
# bleiben aber unter 100000 (kein vorzeitiger 5-/6-Stellen-Rollover-Fehler).
OUTLIER_DELTAS: dict[str, Decimal] = {
    "sensor.nordgrid_electricity_total": Decimal("5000.0"),
    "sensor.nordheat_district_total": Decimal("8000.0"),
    "sensor.demo_gas_meter": Decimal("2000.0"),
    "sensor.aquanord_cold_water_total": Decimal("500.0"),
    "sensor.demo_pv_feed_in_total": Decimal("5000.0"),
}


class MockStateStore:
    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._states: dict[str, dict[str, Any]] = build_initial_states()

    def list_states(self) -> list[dict[str, Any]]:
        with self._lock:
            return copy.deepcopy(list(self._states.values()))

    def get_state(self, entity_id: str) -> dict[str, Any] | None:
        with self._lock:
            state = self._states.get(entity_id)
            return copy.deepcopy(state) if state is not None else None

    def apply_deltas(
        self,
        deltas: dict[str, Decimal],
        entity_filter: str | None = None,
    ) -> tuple[str, dict[str, str]] | None:
        with self._lock:
            if entity_filter is not None and entity_filter not in deltas:
                return None
            now = utc_now_iso()
            updated: dict[str, str] = {}
            targets = {entity_filter: deltas[entity_filter]} if entity_filter else deltas
            for entity_id, delta in targets.items():
                current = Decimal(self._states[entity_id]["state"])
                new_value = format_decimal(current + delta)
                self._states[entity_id]["state"] = new_value
                self._states[entity_id]["last_changed"] = now
                self._states[entity_id]["last_updated"] = now
                updated[entity_id] = new_value
            return now, updated

    def reset(self) -> tuple[str, dict[str, str]]:
        with self._lock:
            self._states = build_initial_states()
            now = utc_now_iso()
            snapshot = {eid: data["state"] for eid, data in self._states.items()}
            return now, snapshot


class HomeAssistantMockHandler(BaseHTTPRequestHandler):
    expected_token: str = DEFAULT_TOKEN
    store: MockStateStore = MockStateStore()

    def _send_json(self, status: int, payload: Any) -> None:
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def _is_authorized(self) -> bool:
        auth = self.headers.get("Authorization", "")
        expected = f"Bearer {self.expected_token}"
        return hmac.compare_digest(auth.encode("utf-8"), expected.encode("utf-8"))

    def _handle_mock_control(self, path: str, query: dict[str, list[str]]) -> bool:
        entity_filter = query.get("entity_id", [None])[0]

        if path == "/mock/bump":
            result = self.store.apply_deltas(BUMP_DELTAS, entity_filter=entity_filter)
            if result is None:
                self._send_json(404, {"message": f"Unknown numeric mock entity: {entity_filter}"})
                return True
            now, updated = result
            self._send_json(200, {"status": "bumped", "updated_at": now, "states": updated})
            return True

        if path == "/mock/outlier":
            result = self.store.apply_deltas(OUTLIER_DELTAS, entity_filter=entity_filter)
            if result is None:
                self._send_json(404, {"message": f"Unknown numeric mock entity: {entity_filter}"})
                return True
            now, updated = result
            self._send_json(200, {"status": "outlier_applied", "updated_at": now, "states": updated})
            return True

        if path == "/mock/reset":
            now, snapshot = self.store.reset()
            self._send_json(200, {"status": "reset", "updated_at": now, "states": snapshot})
            return True

        return False

    def do_POST(self) -> None:
        parsed = urlparse(self.path)
        path = parsed.path.rstrip("/") or "/"
        query = parse_qs(parsed.query)
        if self._handle_mock_control(path, query):
            return
        self._send_json(405, {"message": "Method Not Allowed"})

    def do_GET(self) -> None:
        parsed = urlparse(self.path)
        path = parsed.path.rstrip("/") or "/"
        query = parse_qs(parsed.query)

        if self._handle_mock_control(path, query):
            return

        if not self._is_authorized():
            self._send_json(401, {"message": "401: Unauthorized"})
            return

        if path == "/api":
            self._send_json(200, {"message": "API running."})
        elif path == "/api/states":
            self._send_json(200, self.store.list_states())
        elif path.startswith("/api/states/"):
            entity_id = path.removeprefix("/api/states/")
            state = self.store.get_state(entity_id)
            if state is None:
                self._send_json(404, {"message": "Entity not found."})
            else:
                self._send_json(200, state)
        else:
            self._send_json(404, {"message": f"Unknown endpoint: {path}"})


def main() -> None:
    parser = argparse.ArgumentParser(description="MeterPulse Home Assistant Mock Server")
    parser.add_argument(
        "--host",
        default=DEFAULT_HOST,
        help=f"Bind-Adresse (Standard: {DEFAULT_HOST}; fuer LAN-Tests 0.0.0.0 angeben)",
    )
    parser.add_argument(
        "--port",
        type=int,
        default=DEFAULT_PORT,
        help=f"Port (Standard: {DEFAULT_PORT})",
    )
    parser.add_argument(
        "--token",
        default=DEFAULT_TOKEN,
        help=f"Bearer-Token (Standard: {DEFAULT_TOKEN}, min. 16 Zeichen fuer MeterPulse)",
    )
    args = parser.parse_args()

    if len(args.token) < 16 or any(ch.isspace() for ch in args.token):
        print(
            "WARNUNG: MeterPulse erzwingt Tokens mit 16..1024 Zeichen ohne Leer-/Steuerzeichen.",
            file=sys.stderr,
        )

    HomeAssistantMockHandler.expected_token = args.token
    HomeAssistantMockHandler.store = MockStateStore()

    server = ThreadingHTTPServer((args.host, args.port), HomeAssistantMockHandler)
    print(f"MeterPulse HA Mock aktiv auf http://{args.host}:{args.port}")
    print(f"Token   : {args.token}")
    print(f"Bump    : http://127.0.0.1:{args.port}/mock/bump")
    print(f"Outlier : http://127.0.0.1:{args.port}/mock/outlier")
    print(f"Reset   : http://127.0.0.1:{args.port}/mock/reset")
    print("Beenden mit Strg+C")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nHA Mock sauber beendet.")
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
