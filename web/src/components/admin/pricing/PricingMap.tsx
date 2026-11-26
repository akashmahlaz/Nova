/// <reference types="google.maps" />
import { useEffect, useRef, useState } from 'react'
import { importLibrary, setOptions } from '@googlemaps/js-api-loader'
import { type GeoBounds, type PricingPlace, type PricingZone, novaAdminApi } from '@/lib/api'
import { formatError } from '@/lib/errors'

/** Map colours: the console accent for the selection, green for places with their own prices. */
const ACCENT = '#c96442'
const PRICED = '#3f7d4e'
const MUTED = '#8a8880'

let loaderReady: Promise<void> | null = null
function loadMaps() {
  loaderReady ??= novaAdminApi.getMapsConfig().then(({ api_key }) => {
    setOptions({ key: api_key, v: 'weekly' })
  })
  return loaderReady
}

const BOUNDARY_LAYERS = ['COUNTRY', 'ADMINISTRATIVE_AREA_LEVEL_1', 'ADMINISTRATIVE_AREA_LEVEL_2', 'LOCALITY'] as const

export type MapStatus = 'loading' | 'ready' | 'no-boundaries' | 'error'

/**
 * Google map that outlines the selected place with Google's own boundary layers (data-driven
 * styling, keyed on the place's Google id) and draws pricing zones as H3 hexagons.
 *
 * Exact outlines need a vector Map ID (VITE_GOOGLE_MAP_ID) whose style has the Country,
 *  Administrative area level 1, level 2 and Locality feature layers switched on. Without them the
 * map only zooms to the place and reports `no-boundaries`; nothing is drawn in that case.
 */
export function PricingMap({
  focus,
  context,
  zones,
  selectedZones,
  onZoneClick,
  onStatus,
}: {
  /** The place being priced: filled. */
  focus: PricingPlace | null
  /** Its parent, outlined only, for orientation. */
  context: PricingPlace | null
  zones: PricingZone[]
  selectedZones: Set<string>
  onZoneClick: (zone: PricingZone, additive: boolean) => void
  onStatus?: (status: MapStatus, message?: string) => void
}) {
  const el = useRef<HTMLDivElement | null>(null)
  const map = useRef<google.maps.Map | null>(null)
  const hexes = useRef<Map<string, google.maps.Polygon>>(new Map())
  const [ready, setReady] = useState(false)
  const [boundaries, setBoundaries] = useState(false)
  const clickRef = useRef(onZoneClick)
  clickRef.current = onZoneClick
  const statusRef = useRef(onStatus)
  statusRef.current = onStatus

  useEffect(() => {
    let cancelled = false
    ;(async () => {
      try {
        await loadMaps()
        const { Map } = await importLibrary('maps')
        if (cancelled || !el.current) return
        const mapId = (import.meta.env.VITE_GOOGLE_MAP_ID as string | undefined)?.trim() || undefined
        const m = new Map(el.current, {
          center: { lat: 39.8, lng: -98.6 },
          zoom: 4,
          mapId,
          mapTypeControl: false,
          streetViewControl: false,
          fullscreenControl: false,
          clickableIcons: false,
          gestureHandling: 'greedy',
        })
        map.current = m
        const sync = () => {
          const ok = Boolean(mapId) && BOUNDARY_LAYERS.some((t) => m.getFeatureLayer(google.maps.FeatureType[t])?.isAvailable)
          setBoundaries(ok)
          statusRef.current?.(ok ? 'ready' : 'no-boundaries')
        }
        m.addListener('mapcapabilities_changed', sync)
        google.maps.event.addListenerOnce(m, 'idle', sync)
        setReady(true)
      } catch (e) {
        statusRef.current?.('error', formatError(e))
      }
    })()
    return () => {
      cancelled = true
    }
  }, [])

  // Camera follows the focused place.
  useEffect(() => {
    const m = map.current
    if (!ready || !m || !focus) return
    if (focus.bounds) m.fitBounds(toLiteral(focus.bounds), 24)
    else {
      m.setCenter({ lat: focus.center_lat, lng: focus.center_lng })
      m.setZoom(focus.level === 'country' ? 4 : focus.level === 'state' ? 6 : 11)
    }
  }, [ready, focus?.level, focus?.id]) // eslint-disable-line react-hooks/exhaustive-deps

  // Boundary highlight: one style function on every boundary layer, matching by Google id.
  useEffect(() => {
    const m = map.current
    if (!ready || !m) return
    const focusId = focus?.google_place_id ?? null
    const contextId = context?.google_place_id ?? null
    const zoneMode = zones.length > 0
    for (const t of BOUNDARY_LAYERS) {
      const layer = m.getFeatureLayer(google.maps.FeatureType[t])
      if (!layer?.isAvailable) continue
      layer.style = (o) => {
        const id = (o.feature as google.maps.PlaceFeature).placeId
        if (id && id === focusId)
          return zoneMode
            ? { strokeColor: ACCENT, strokeOpacity: 1, strokeWeight: 2.5, fillOpacity: 0 }
            : { strokeColor: ACCENT, strokeOpacity: 1, strokeWeight: 2.5, fillColor: ACCENT, fillOpacity: 0.16 }
        if (id && id === contextId) return { strokeColor: MUTED, strokeOpacity: 0.9, strokeWeight: 1.5, fillOpacity: 0 }
        return null
      }
    }
  }, [ready, boundaries, focus, context, zones.length])

  // Zones: create polygons when the list changes, restyle when the selection changes.
  useEffect(() => {
    const m = map.current
    if (!ready || !m) return
    for (const p of hexes.current.values()) p.setMap(null)
    hexes.current = new Map()
    for (const z of zones) {
      const poly = new google.maps.Polygon({ map: m, paths: z.boundary.map(([lat, lng]) => ({ lat, lng })) })
      poly.addListener('click', (e: google.maps.PolyMouseEvent) => {
        const ev = e.domEvent as MouseEvent | undefined
        clickRef.current(z, Boolean(ev && (ev.shiftKey || ev.metaKey || ev.ctrlKey)))
      })
      hexes.current.set(z.h3_index, poly)
    }
    return () => {
      for (const p of hexes.current.values()) p.setMap(null)
    }
  }, [ready, zones])

  useEffect(() => {
    for (const z of zones) {
      const poly = hexes.current.get(z.h3_index)
      if (!poly) continue
      const on = selectedZones.has(z.h3_index)
      const color = on ? ACCENT : z.has_rule ? PRICED : MUTED
      poly.setOptions({
        strokeColor: color,
        strokeOpacity: on ? 1 : 0.6,
        strokeWeight: on ? 2.5 : 1,
        fillColor: color,
        fillOpacity: on ? 0.32 : z.has_rule ? 0.2 : 0.05,
        zIndex: on ? 2 : 1,
      })
    }
  }, [zones, selectedZones])

  return <div ref={el} className="size-full" role="region" aria-label="Map of the selected place" />
}

function toLiteral(b: GeoBounds): google.maps.LatLngBoundsLiteral {
  return { west: b.west, south: b.south, east: b.east, north: b.north }
}
