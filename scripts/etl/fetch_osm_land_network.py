#!/usr/bin/env python3
"""Fetch and simplify real OSM freight highway & rail corridors around USLAX, USNYC, USHOU.

Outputs:
  1. data/land-network/network.geojson
  2. backend/src/main/resources/db/migration/V6__seed_land_network.sql

If Overpass API is unreachable or returns empty segments for a corridor, falls back to
curated real-coordinate geometry for that corridor and records geometry_source clearly.
"""

from __future__ import annotations

import argparse
import json
import math
import time
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_GEOJSON = REPO_ROOT / "data" / "land-network" / "network.geojson"
DEFAULT_SQL = REPO_ROOT / "backend" / "src" / "main" / "resources" / "db" / "migration" / "V6__seed_land_network.sql"

OVERPASS_ENDPOINTS = [
    "https://overpass-api.de/api/interpreter",
    "https://overpass.kumi.systems/api/interpreter",
]

# Expanded hinterland bounding boxes (south, west, north, east) for Overpass
HINTERLAND_BBOX: dict[str, tuple[float, float, float, float]] = {
    "USLAX": (33.71, -118.34, 34.03, -118.10),
    "USNYC": (40.58, -74.26, 40.82, -73.98),
    "USHOU": (29.58, -95.36, 29.85, -94.96),
}


@dataclass(frozen=True)
class CorridorSpec:
    corridor_code: str
    port_code: str
    name_en: str
    name_zh: str
    mode: str  # HIGHWAY | RAIL
    road_ref: str
    free_flow_speed_kph: float
    capacity_veh_per_hr: int
    overpass_query_filter: str
    bbox: tuple[float, float, float, float]  # (s, w, n, e)
    fallback_lines: list[list[list[float]]]


@dataclass(frozen=True)
class HubSpec:
    hub_code: str
    port_code: str
    linked_zone_code: str
    name_en: str
    name_zh: str
    hub_type: str  # PORT_GATE | INTERMODAL_YARD
    mode: str  # ROAD | RAIL | MULTIMODAL
    capacity_teu_per_hr: int
    lon: float
    lat: float


CORRIDORS: list[CorridorSpec] = [
    # ─── USLAX (Los Angeles / Long Beach) ────────────────────────────
    CorridorSpec(
        corridor_code="USLAX_HWY_I710",
        port_code="USLAX",
        name_en="I-710 Long Beach Freight Freeway",
        name_zh="I-710 长滩货运高速",
        mode="HIGHWAY",
        road_ref="I 710",
        free_flow_speed_kph=96.0,
        capacity_veh_per_hr=9200,
        overpass_query_filter='way["highway"="motorway"]["ref"~"(^|[; ])I 710([; ]|$)"]',
        bbox=(33.745, -118.235, 34.015, -118.150),
        fallback_lines=[[
            [-118.2156, 33.7530], [-118.2125, 33.7700], [-118.2062, 33.7885],
            [-118.2055, 33.8165], [-118.2045, 33.8450], [-118.1980, 33.8750],
            [-118.1870, 33.9030], [-118.1760, 33.9320], [-118.1690, 33.9620],
            [-118.1650, 33.9920], [-118.1620, 34.0120],
        ]],
    ),
    CorridorSpec(
        corridor_code="USLAX_HWY_I110",
        port_code="USLAX",
        name_en="I-110 Harbor Freeway",
        name_zh="I-110 港口高速走廊",
        mode="HIGHWAY",
        road_ref="I 110",
        free_flow_speed_kph=98.0,
        capacity_veh_per_hr=9600,
        overpass_query_filter='way["highway"="motorway"]["ref"~"(^|[; ])I 110([; ]|$)"]',
        bbox=(33.715, -118.315, 34.015, -118.260),
        fallback_lines=[[
            [-118.2885, 33.7200], [-118.2895, 33.7450], [-118.2890, 33.7750],
            [-118.2850, 33.8050], [-118.2820, 33.8420], [-118.2805, 33.8780],
            [-118.2800, 33.9160], [-118.2798, 33.9520], [-118.2785, 33.9900],
            [-118.2740, 34.0120],
        ]],
    ),
    CorridorSpec(
        corridor_code="USLAX_HWY_SR47",
        port_code="USLAX",
        name_en="SR-47 Terminal Island Freeway",
        name_zh="SR-47 端子岛疏港快线",
        mode="HIGHWAY",
        road_ref="CA 47",
        free_flow_speed_kph=80.0,
        capacity_veh_per_hr=5400,
        overpass_query_filter='way["highway"~"motorway|trunk"]["ref"~"CA 47|SR 47"]',
        bbox=(33.725, -118.290, 33.815, -118.210),
        fallback_lines=[[
            [-118.2805, 33.7505], [-118.2680, 33.7510], [-118.2500, 33.7550],
            [-118.2340, 33.7600], [-118.2295, 33.7760], [-118.2260, 33.7960],
            [-118.2200, 33.8110],
        ]],
    ),
    CorridorSpec(
        corridor_code="USLAX_HWY_I405",
        port_code="USLAX",
        name_en="I-405 South Bay Port Connector",
        name_zh="I-405 南湾港口联络高速",
        mode="HIGHWAY",
        road_ref="I 405",
        free_flow_speed_kph=100.0,
        capacity_veh_per_hr=10400,
        overpass_query_filter='way["highway"="motorway"]["ref"~"(^|[; ])I 405([; ]|$)"]',
        bbox=(33.785, -118.335, 33.890, -118.105),
        fallback_lines=[[
            [-118.3300, 33.8750], [-118.3080, 33.8590], [-118.2810, 33.8450],
            [-118.2510, 33.8330], [-118.2220, 33.8295], [-118.1980, 33.8290],
            [-118.1650, 33.8260], [-118.1320, 33.8120], [-118.1100, 33.7960],
        ]],
    ),
    CorridorSpec(
        corridor_code="USLAX_RAIL_ALAMEDA",
        port_code="USLAX",
        name_en="Alameda Corridor Freight Trench",
        name_zh="阿拉米达货运铁路专廊",
        mode="RAIL",
        road_ref="Alameda Corridor",
        free_flow_speed_kph=64.0,
        capacity_veh_per_hr=120,
        overpass_query_filter='way["railway"="rail"]["name"~"Alameda Corridor",i]',
        bbox=(33.735, -118.265, 34.015, -118.185),
        fallback_lines=[[
            [-118.2480, 33.7560], [-118.2410, 33.7820], [-118.2340, 33.8100],
            [-118.2295, 33.8400], [-118.2260, 33.8750], [-118.2245, 33.9100],
            [-118.2230, 33.9450], [-118.2200, 33.9800], [-118.2060, 34.0060],
        ]],
    ),
    CorridorSpec(
        corridor_code="USLAX_RAIL_SANPEDRO",
        port_code="USLAX",
        name_en="San Pedro Subdivision Port Lead",
        name_zh="圣佩德罗港区铁路支线",
        mode="RAIL",
        road_ref="San Pedro Sub",
        free_flow_speed_kph=56.0,
        capacity_veh_per_hr=90,
        overpass_query_filter='way["railway"="rail"]["name"~"San Pedro Subdivision|Harbor Subdivision|Pier A",i]',
        bbox=(33.735, -118.295, 33.845, -118.190),
        fallback_lines=[[
            [-118.2720, 33.7480], [-118.2580, 33.7600], [-118.2450, 33.7700],
            [-118.2360, 33.7860], [-118.2270, 33.8020], [-118.2150, 33.8220],
            [-118.2010, 33.8400],
        ]],
    ),

    # ─── USNYC (New York / New Jersey) ───────────────────────────────
    CorridorSpec(
        corridor_code="USNYC_HWY_I95",
        port_code="USNYC",
        name_en="I-95 NJ Turnpike Freight Corridor",
        name_zh="I-95 新泽西收费高速货运段",
        mode="HIGHWAY",
        road_ref="I 95",
        free_flow_speed_kph=104.0,
        capacity_veh_per_hr=10800,
        overpass_query_filter='way["highway"="motorway"]["ref"~"(^|[; ])I 95([; ]|$)"]',
        bbox=(40.610, -74.225, 40.815, -74.035),
        fallback_lines=[[
            [-74.2120, 40.6250], [-74.1980, 40.6520], [-74.1780, 40.6780],
            [-74.1600, 40.6980], [-74.1420, 40.7180], [-74.1220, 40.7420],
            [-74.0950, 40.7680], [-74.0720, 40.7900], [-74.0520, 40.8100],
        ]],
    ),
    CorridorSpec(
        corridor_code="USNYC_HWY_I78",
        port_code="USNYC",
        name_en="I-78 Newark Bay Extension",
        name_zh="I-78 纽瓦克湾跨海延伸线",
        mode="HIGHWAY",
        road_ref="I 78",
        free_flow_speed_kph=96.0,
        capacity_veh_per_hr=8600,
        overpass_query_filter='way["highway"="motorway"]["ref"~"(^|[; ])I 78([; ]|$)"]',
        bbox=(40.675, -74.255, 40.735, -74.025),
        fallback_lines=[[
            [-74.2480, 40.7030], [-74.2160, 40.7040], [-74.1850, 40.7030],
            [-74.1560, 40.6980], [-74.1280, 40.6930], [-74.0980, 40.7050],
            [-74.0650, 40.7150], [-74.0350, 40.7220],
        ]],
    ),
    CorridorSpec(
        corridor_code="USNYC_HWY_US1_9",
        port_code="USNYC",
        name_en="US-1/9 Port Newark Arterial",
        name_zh="US-1/9 纽瓦克港集卡主动脉",
        mode="HIGHWAY",
        road_ref="US 1;US 9",
        free_flow_speed_kph=80.0,
        capacity_veh_per_hr=6400,
        overpass_query_filter='way["highway"~"motorway|trunk"]["ref"~"US 1.*9|US 9"]',
        bbox=(40.630, -74.235, 40.765, -74.085),
        fallback_lines=[[
            [-74.2220, 40.6380], [-74.2050, 40.6580], [-74.1880, 40.6780],
            [-74.1720, 40.6960], [-74.1520, 40.7160], [-74.1250, 40.7350],
            [-74.0950, 40.7520],
        ]],
    ),
    CorridorSpec(
        corridor_code="USNYC_HWY_I278",
        port_code="USNYC",
        name_en="I-278 Staten Island Freight Link",
        name_zh="I-278 斯塔滕岛货运通道",
        mode="HIGHWAY",
        road_ref="I 278",
        free_flow_speed_kph=88.0,
        capacity_veh_per_hr=7600,
        overpass_query_filter='way["highway"="motorway"]["ref"~"(^|[; ])I 278([; ]|$)"]',
        bbox=(40.595, -74.205, 40.648, -74.030),
        fallback_lines=[[
            [-74.1980, 40.6360], [-74.1780, 40.6250], [-74.1480, 40.6140],
            [-74.1150, 40.6100], [-74.0800, 40.6080], [-74.0420, 40.6080],
        ]],
    ),
    CorridorSpec(
        corridor_code="USNYC_RAIL_EXPRESS",
        port_code="USNYC",
        name_en="ExpressRail Port Newark / Elizabeth Lead",
        name_zh="ExpressRail 港区海铁联运专线",
        mode="RAIL",
        road_ref="ExpressRail",
        free_flow_speed_kph=48.0,
        capacity_veh_per_hr=100,
        overpass_query_filter='way["railway"="rail"]["name"~"ExpressRail|Port Newark|Chemical Coast|Newark Bay",i]',
        bbox=(40.645, -74.195, 40.715, -74.115),
        fallback_lines=[[
            [-74.1610, 40.6630], [-74.1560, 40.6750], [-74.1490, 40.6880],
            [-74.1420, 40.6970], [-74.1550, 40.7060], [-74.1760, 40.7110],
        ]],
    ),
    CorridorSpec(
        corridor_code="USNYC_RAIL_CHEMCOAST",
        port_code="USNYC",
        name_en="Conrail Chemical Coast & Lehigh Corridor",
        name_zh="Conrail 化学海岸货运铁路干线",
        mode="RAIL",
        road_ref="Chemical Coast",
        free_flow_speed_kph=60.0,
        capacity_veh_per_hr=110,
        overpass_query_filter='way["railway"="rail"]["name"~"Chemical Coast|Lehigh Line|National Docks|Northern Branch",i]',
        bbox=(40.600, -74.245, 40.790, -74.055),
        fallback_lines=[[
            [-74.2280, 40.6050], [-74.2050, 40.6340], [-74.1850, 40.6620],
            [-74.1680, 40.6900], [-74.1480, 40.7180], [-74.1120, 40.7420],
            [-74.0720, 40.7680], [-74.0580, 40.7850],
        ]],
    ),

    # ─── USHOU (Houston) ─────────────────────────────────────────────
    CorridorSpec(
        corridor_code="USHOU_HWY_SH225",
        port_code="USHOU",
        name_en="SH-225 La Porte Freight Freeway",
        name_zh="SH-225 拉波特货运高速",
        mode="HIGHWAY",
        road_ref="TX 225",
        free_flow_speed_kph=96.0,
        capacity_veh_per_hr=8400,
        overpass_query_filter='way["highway"~"motorway|trunk"]["ref"~"TX 225|SH 225"]',
        bbox=(29.660, -95.275, 29.735, -95.005),
        fallback_lines=[[
            [-95.2650, 29.7110], [-95.2300, 29.7115], [-95.1900, 29.7120],
            [-95.1500, 29.7115], [-95.1100, 29.7080], [-95.0680, 29.6980],
            [-95.0250, 29.6780],
        ]],
    ),
    CorridorSpec(
        corridor_code="USHOU_HWY_SH146",
        port_code="USHOU",
        name_en="SH-146 Bayport & Barbours Cut Expressway",
        name_zh="SH-146 贝波特/巴伯斯角疏港快线",
        mode="HIGHWAY",
        road_ref="TX 146",
        free_flow_speed_kph=92.0,
        capacity_veh_per_hr=7200,
        overpass_query_filter='way["highway"~"motorway|trunk"]["ref"~"TX 146|SH 146"]',
        bbox=(29.590, -95.060, 29.740, -94.985),
        fallback_lines=[[
            [-95.0160, 29.5950], [-95.0220, 29.6220], [-95.0260, 29.6480],
            [-95.0250, 29.6760], [-95.0180, 29.7020], [-95.0050, 29.7300],
        ]],
    ),
    CorridorSpec(
        corridor_code="USHOU_HWY_I610",
        port_code="USHOU",
        name_en="I-610 East Loop Ship Channel Crossing",
        name_zh="I-610 东环航道货运段",
        mode="HIGHWAY",
        road_ref="I 610",
        free_flow_speed_kph=96.0,
        capacity_veh_per_hr=9400,
        overpass_query_filter='way["highway"="motorway"]["ref"~"(^|[; ])I 610([; ]|$)"]',
        bbox=(29.690, -95.290, 29.795, -95.245),
        fallback_lines=[[
            [-95.2760, 29.6980], [-95.2680, 29.7180], [-95.2645, 29.7360],
            [-95.2650, 29.7580], [-95.2690, 29.7780], [-95.2780, 29.7920],
        ]],
    ),
    CorridorSpec(
        corridor_code="USHOU_HWY_BW8",
        port_code="USHOU",
        name_en="Beltway 8 East Freight Belt",
        name_zh="Beltway 8 东段外环货运通道",
        mode="HIGHWAY",
        road_ref="Beltway 8",
        free_flow_speed_kph=104.0,
        capacity_veh_per_hr=8800,
        overpass_query_filter='way["highway"="motorway"]["name"~"Beltway 8|Sam Houston Tollway",i]',
        bbox=(29.640, -95.175, 29.830, -95.115),
        fallback_lines=[[
            [-95.1580, 29.6480], [-95.1560, 29.6800], [-95.1540, 29.7120],
            [-95.1520, 29.7440], [-95.1530, 29.7760], [-95.1580, 29.8080],
            [-95.1620, 29.8260],
        ]],
    ),
    CorridorSpec(
        corridor_code="USHOU_RAIL_PTRA",
        port_code="USHOU",
        name_en="PTRA Port Terminal Railroad Association Loop",
        name_zh="PTRA 港务局环线货运铁路",
        mode="RAIL",
        road_ref="PTRA",
        free_flow_speed_kph=48.0,
        capacity_veh_per_hr=110,
        overpass_query_filter='way["railway"="rail"]["operator"~"PTRA|Port Terminal",i]',
        bbox=(29.680, -95.295, 29.780, -95.020),
        fallback_lines=[[
            [-95.2800, 29.7460], [-95.2420, 29.7360], [-95.2050, 29.7260],
            [-95.1620, 29.7180], [-95.1150, 29.7150], [-95.0680, 29.7080],
            [-95.0280, 29.6920],
        ]],
    ),
    CorridorSpec(
        corridor_code="USHOU_RAIL_UP_GLIDDEN",
        port_code="USHOU",
        name_en="UP Strang / Englewood Freight Corridor",
        name_zh="UP 斯特兰/恩格尔伍德货运铁路",
        mode="RAIL",
        road_ref="UP Strang Sub",
        free_flow_speed_kph=64.0,
        capacity_veh_per_hr=125,
        overpass_query_filter='way["railway"="rail"]["name"~"Strang|Baytown|Glidden|Englewood",i]',
        bbox=(29.605, -95.335, 29.825, -95.005),
        fallback_lines=[[
            [-95.3200, 29.7840], [-95.2860, 29.7760], [-95.2450, 29.7580],
            [-95.1950, 29.7280], [-95.1380, 29.6980], [-95.0750, 29.6620],
            [-95.0220, 29.6220],
        ]],
    ),
]


HUBS: list[HubSpec] = [
    # ─── USLAX ───────────────────────────────────────────────────────
    HubSpec("USLAX_GATE_PIER400", "USLAX", "USLAX_BERTH",
            "Pier 400 / TraPac Terminal Gate", "Pier 400 / TraPac 码头闸口",
            "PORT_GATE", "ROAD", 460, -118.2528, 33.7442),
    HubSpec("USLAX_GATE_LB_MIDDLE", "USLAX", "USLAX_BERTH",
            "Long Beach Middle Harbor Gate", "长滩中港集装箱码头闸口",
            "PORT_GATE", "ROAD", 420, -118.2102, 33.7536),
    HubSpec("USLAX_YARD_ICTF", "USLAX", "USLAX_BERTH",
            "ICTF Intermodal Container Transfer Facility", "ICTF 近港铁水联运场站",
            "INTERMODAL_YARD", "MULTIMODAL", 380, -118.2286, 33.8095),
    HubSpec("USLAX_YARD_HOBART", "USLAX", "USLAX_BERTH",
            "BNSF Hobart Inland Yard", "BNSF Hobart 东洛杉矶内陆场站",
            "INTERMODAL_YARD", "RAIL", 520, -118.1872, 33.9978),

    # ─── USNYC ───────────────────────────────────────────────────────
    HubSpec("USNYC_GATE_NEWARK", "USNYC", "USNYC_BERTH",
            "Port Newark Container Terminal Gate", "纽瓦克港集装箱码头闸口",
            "PORT_GATE", "ROAD", 410, -74.1496, 40.6894),
    HubSpec("USNYC_GATE_ELIZABETH", "USNYC", "USNYC_BERTH",
            "APM / Maher Elizabeth Terminal Gate", "伊丽莎白 APM/Maher 码头闸口",
            "PORT_GATE", "ROAD", 440, -74.1558, 40.6738),
    HubSpec("USNYC_YARD_EXPRESSRAIL", "USNYC", "USNYC_BERTH",
            "ExpressRail Elizabeth On-Dock Yard", "ExpressRail 伊丽莎白码头铁路场站",
            "INTERMODAL_YARD", "MULTIMODAL", 340, -74.1482, 40.6812),
    HubSpec("USNYC_YARD_CROXTON", "USNYC", "USNYC_BERTH",
            "NS Croxton Intermodal Yard", "NS Croxton 内陆多式联运场站",
            "INTERMODAL_YARD", "RAIL", 390, -74.0695, 40.7685),

    # ─── USHOU ───────────────────────────────────────────────────────
    HubSpec("USHOU_GATE_BARBOURS", "USHOU", "USHOU_BERTH",
            "Barbours Cut Terminal Gate", "巴伯斯角集装箱码头闸口",
            "PORT_GATE", "ROAD", 350, -95.0168, 29.6836),
    HubSpec("USHOU_GATE_BAYPORT", "USHOU", "USHOU_BERTH",
            "Bayport Container Terminal Gate", "贝波特集装箱码头闸口",
            "PORT_GATE", "ROAD", 380, -95.0124, 29.6164),
    HubSpec("USHOU_GATE_TURNING", "USHOU", "USHOU_BERTH",
            "Turning Basin Terminal Gate", "回转池码头货运闸口",
            "PORT_GATE", "ROAD", 290, -95.2865, 29.7492),
    HubSpec("USHOU_YARD_SETTEGAST", "USHOU", "USHOU_BERTH",
            "UP Settegast Intermodal Yard", "UP Settegast 内陆铁路编组场",
            "INTERMODAL_YARD", "MULTIMODAL", 360, -95.2918, 29.8124),
]


def haversine_km(lon1: float, lat1: float, lon2: float, lat2: float) -> float:
    r = 6371.0088
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp = math.radians(lat2 - lat1)
    dl = math.radians(lon2 - lon1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.atan2(math.sqrt(a), math.sqrt(max(0.0, 1.0 - a)))


def multilinestring_length_km(lines: list[list[list[float]]]) -> float:
    total = 0.0
    for line in lines:
        for i in range(1, len(line)):
            total += haversine_km(line[i - 1][0], line[i - 1][1], line[i][0], line[i][1])
    return round(max(total, 0.5), 2)


def _point_to_segment_dist(px: float, py: float, ax: float, ay: float, bx: float, by: float) -> float:
    dx, dy = bx - ax, by - ay
    if dx == 0.0 and dy == 0.0:
        return math.hypot(px - ax, py - ay)
    t = max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy) / (dx * dx + dy * dy)))
    return math.hypot(px - (ax + t * dx), py - (ay + t * dy))


def douglas_peucker(points: list[list[float]], tolerance: float) -> list[list[float]]:
    if len(points) <= 2:
        return points
    max_dist = -1.0
    index = 0
    ax, ay = points[0]
    bx, by = points[-1]
    for i in range(1, len(points) - 1):
        dist = _point_to_segment_dist(points[i][0], points[i][1], ax, ay, bx, by)
        if dist > max_dist:
            max_dist = dist
            index = i
    if max_dist > tolerance:
        left = douglas_peucker(points[: index + 1], tolerance)
        right = douglas_peucker(points[index:], tolerance)
        return left[:-1] + right
    return [points[0], points[-1]]


def clip_and_chain_ways(ways: list[list[list[float]]], bbox: tuple[float, float, float, float],
                        tolerance: float = 0.00045) -> list[list[list[float]]]:
    s, w, n, e = bbox
    margin = 0.005
    clipped: list[list[list[float]]] = []
    for way in ways:
        seg: list[list[float]] = []
        for lon, lat in way:
            if (s - margin) <= lat <= (n + margin) and (w - margin) <= lon <= (e + margin):
                pt = [round(lon, 5), round(lat, 5)]
                if not seg or seg[-1] != pt:
                    seg.append(pt)
            else:
                if len(seg) >= 2:
                    clipped.append(seg)
                seg = []
        if len(seg) >= 2:
            clipped.append(seg)

    if not clipped:
        return []

    # Deduplicate exact reversed duplicates & greedily chain touching endpoints
    def key(pt: list[float]) -> tuple[float, float]:
        return (round(pt[0], 4), round(pt[1], 4))

    used = [False] * len(clipped)
    merged: list[list[list[float]]] = []
    for i in range(len(clipped)):
        if used[i]:
            continue
        used[i] = True
        chain = list(clipped[i])
        extended = True
        while extended:
            extended = False
            tail = key(chain[-1])
            head = key(chain[0])
            for j in range(len(clipped)):
                if used[j]:
                    continue
                cand = clipped[j]
                if key(cand[0]) == tail:
                    chain.extend(cand[1:])
                    used[j] = True
                    extended = True
                elif key(cand[-1]) == tail:
                    chain.extend(reversed(cand[:-1]))
                    used[j] = True
                    extended = True
                elif key(cand[-1]) == head:
                    chain = cand[:-1] + chain
                    used[j] = True
                    extended = True
                elif key(cand[0]) == head:
                    chain = list(reversed(cand[1:])) + chain
                    used[j] = True
                    extended = True
        if len(chain) >= 2:
            simplified = douglas_peucker(chain, tolerance)
            if len(simplified) >= 2:
                merged.append(simplified)

    # Keep the longest non-overlapping segments to avoid dual-carriageway clutter while keeping real shape
    merged.sort(key=lambda ln: multilinestring_length_km([ln]), reverse=True)
    # Deduplicate & keep substantial real segments (one-way dual carriageways are fine; exclude tiny ramps)
    filtered = [line for line in merged if multilinestring_length_km([line]) >= 0.4]
    if not filtered:
        filtered = merged[:1]
    return filtered[:16]


def fetch_overpass(spec: CorridorSpec, timeout: int = 22) -> list[list[list[float]]]:
    s, w, n, e = spec.bbox
    ql = f"[out:json][timeout:{timeout}];({spec.overpass_query_filter}({s},{w},{n},{e}););out geom;"
    data = urllib.parse.urlencode({"data": ql}).encode("utf-8")
    for endpoint in OVERPASS_ENDPOINTS:
        req = urllib.request.Request(
            endpoint,
            data=data,
            headers={"User-Agent": "AtlasTransit/2.0 (port-hinterland-network-builder)"},
        )
        try:
            with urllib.request.urlopen(req, timeout=timeout + 5) as resp:
                payload = json.loads(resp.read().decode("utf-8"))
                ways: list[list[list[float]]] = []
                for elem in payload.get("elements", []):
                    geom = elem.get("geometry")
                    if elem.get("type") == "way" and geom and len(geom) >= 2:
                        ways.append([[float(p["lon"]), float(p["lat"])] for p in geom])
                if ways:
                    return ways
        except (urllib.error.URLError, TimeoutError, json.JSONDecodeError, OSError) as exc:
            print(f"  [warn] {spec.corridor_code} via {endpoint} failed: {exc}", flush=True)
    return []


def sql_escape(text: str) -> str:
    return text.replace("'", "''")


def build_network(offline: bool = False) -> dict[str, Any]:
    features: list[dict[str, Any]] = []
    corridor_records: list[dict[str, Any]] = []

    for spec in CORRIDORS:
        geometry_source = "CURATED_FALLBACK"
        lines = spec.fallback_lines
        if not offline:
            print(f"Fetching OSM geometry for {spec.corridor_code} ({spec.road_ref})...", flush=True)
            raw_ways = fetch_overpass(spec)
            if raw_ways:
                simplified = clip_and_chain_ways(raw_ways, spec.bbox)
                total_len = multilinestring_length_km(simplified)
                if simplified and total_len >= 1.5:
                    lines = simplified
                    geometry_source = "OSM"
                    print(f"  -> OSM OK: {len(lines)} segment(s), {total_len:.2f} km", flush=True)
                else:
                    print(f"  -> OSM result too sparse ({total_len:.2f} km); using curated fallback", flush=True)
            else:
                print("  -> No OSM result; using curated fallback", flush=True)
            time.sleep(0.5)

        length_km = multilinestring_length_km(lines)
        geom = {"type": "MultiLineString", "coordinates": lines}
        record = {
            "corridorCode": spec.corridor_code,
            "portCode": spec.port_code,
            "nameEn": spec.name_en,
            "nameZh": spec.name_zh,
            "mode": spec.mode,
            "roadRef": spec.road_ref,
            "direction": "BIDIRECTIONAL",
            "freeFlowSpeedKph": spec.free_flow_speed_kph,
            "capacityVehPerHr": spec.capacity_veh_per_hr,
            "lengthKm": length_km,
            "geometrySource": geometry_source,
            "geometry": geom,
        }
        corridor_records.append(record)
        features.append({
            "type": "Feature",
            "id": spec.corridor_code,
            "geometry": geom,
            "properties": {k: v for k, v in record.items() if k != "geometry"} | {"entityType": "CORRIDOR"},
        })

    for hub in HUBS:
        geom = {"type": "Point", "coordinates": [hub.lon, hub.lat]}
        features.append({
            "type": "Feature",
            "id": hub.hub_code,
            "geometry": geom,
            "properties": {
                "entityType": "HUB",
                "hubCode": hub.hub_code,
                "portCode": hub.port_code,
                "linkedZoneCode": hub.linked_zone_code,
                "nameEn": hub.name_en,
                "nameZh": hub.name_zh,
                "hubType": hub.hub_type,
                "mode": hub.mode,
                "capacityTeuPerHr": hub.capacity_teu_per_hr,
                "lon": hub.lon,
                "lat": hub.lat,
            },
        })

    return {
        "type": "FeatureCollection",
        "metadata": {
            "generatedBy": "scripts/etl/fetch_osm_land_network.py",
            "attribution": "© OpenStreetMap contributors (ODbL) where geometrySource='OSM'; curated port-corridor alignment fallback otherwise.",
            "corridorCount": len(corridor_records),
            "hubCount": len(HUBS),
        },
        "features": features,
    }


def write_sql(geojson: dict[str, Any], sql_path: Path) -> None:
    lines = [
        "-- Auto-generated by scripts/etl/fetch_osm_land_network.py",
        "-- Seed freight highway corridors, rail leads, and intermodal hubs for USLAX, USNYC, USHOU.",
        "",
        "INSERT INTO land_corridors (",
        "    corridor_code, port_code, name_en, name_zh, mode, road_ref,",
        "    direction, free_flow_speed_kph, capacity_veh_per_hr, length_km, geometry_source, geom",
        ") VALUES",
    ]
    corr_values: list[str] = []
    hub_values: list[str] = []
    for feat in geojson["features"]:
        p = feat["properties"]
        geom_json = sql_escape(json.dumps(feat["geometry"], separators=(",", ":")))
        if p["entityType"] == "CORRIDOR":
            corr_values.append(
                f"    ('{sql_escape(p['corridorCode'])}', '{sql_escape(p['portCode'])}', "
                f"'{sql_escape(p['nameEn'])}', '{sql_escape(p['nameZh'])}', "
                f"'{sql_escape(p['mode'])}', '{sql_escape(p['roadRef'])}', "
                f"'{sql_escape(p['direction'])}', {p['freeFlowSpeedKph']:.1f}, "
                f"{int(p['capacityVehPerHr'])}, {p['lengthKm']:.2f}, "
                f"'{sql_escape(p['geometrySource'])}', "
                f"ST_Multi(ST_SetSRID(ST_GeomFromGeoJSON('{geom_json}'), 4326)))"
            )
        else:
            hub_values.append(
                f"    ('{sql_escape(p['hubCode'])}', '{sql_escape(p['portCode'])}', "
                f"'{sql_escape(p['linkedZoneCode'])}', '{sql_escape(p['nameEn'])}', "
                f"'{sql_escape(p['nameZh'])}', '{sql_escape(p['hubType'])}', "
                f"'{sql_escape(p['mode'])}', {int(p['capacityTeuPerHr'])}, "
                f"{p['lon']:.5f}, {p['lat']:.5f}, "
                f"ST_SetSRID(ST_MakePoint({p['lon']:.5f}, {p['lat']:.5f}), 4326))"
            )

    lines.append(",\n".join(corr_values) + "\nON CONFLICT (corridor_code) DO NOTHING;\n")
    lines.extend([
        "INSERT INTO land_hubs (",
        "    hub_code, port_code, linked_zone_code, name_en, name_zh,",
        "    hub_type, mode, capacity_teu_per_hr, lon, lat, geom",
        ") VALUES",
        ",\n".join(hub_values) + "\nON CONFLICT (hub_code) DO NOTHING;\n",
    ])
    sql_path.parent.mkdir(parents=True, exist_ok=True)
    sql_path.write_text("\n".join(lines), encoding="utf-8")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--offline", action="store_true", help="Skip Overpass and emit curated fallback geometry")
    parser.add_argument("--geojson-out", type=Path, default=DEFAULT_GEOJSON)
    parser.add_argument("--sql-out", type=Path, default=DEFAULT_SQL)
    args = parser.parse_args()

    geojson = build_network(offline=args.offline)
    args.geojson_out.parent.mkdir(parents=True, exist_ok=True)
    args.geojson_out.write_text(json.dumps(geojson, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    write_sql(geojson, args.sql_out)

    osm_count = sum(
        1 for f in geojson["features"]
        if f["properties"]["entityType"] == "CORRIDOR" and f["properties"]["geometrySource"] == "OSM"
    )
    corr_count = sum(1 for f in geojson["features"] if f["properties"]["entityType"] == "CORRIDOR")
    size_kb = args.geojson_out.stat().st_size / 1024.0
    print(f"Wrote {args.geojson_out} ({size_kb:.1f} KB) and {args.sql_out}")
    print(f"Corridors: {corr_count} ({osm_count} live OSM, {corr_count - osm_count} curated fallback); Hubs: {len(HUBS)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
