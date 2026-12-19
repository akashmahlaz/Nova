import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { ChevronRight, MapPinned, Search } from 'lucide-react'
import { toast } from 'sonner'
import {
  type PricingCity,
  type PricingCountry,
  type PricingLevel,
  type PricingPlace,
  type PricingRule,
  type PricingScope,
  type PricingState,
  type PricingZone,
  novaAdminApi,
} from '@/lib/api'
import { formatError } from '@/lib/errors'
import { count } from '@/lib/format'
import {
  Breadcrumb,
  BreadcrumbItem,
  BreadcrumbLink,
  BreadcrumbList,
  BreadcrumbPage,
  BreadcrumbSeparator,
} from '@/components/ui/breadcrumb'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { cn } from 'cn'
import { type MapStatus, PricingMap } from './pricing/PricingMap'
import { RateCardEditor } from './pricing/RateCardEditor'

const DEFAULT_COUNTRY = 'US'
const CHILD: Record<PricingLevel, string> = { country: 'States', state: 'Cities', city: 'Zones', zone: '' }

interface Row {
  key: string
  name: string
  meta: string
  hasRule: boolean
  rulesBelow: number
}

/**
 * Set prices: pick a country, then a state, a city and its H3 zones. Every level can have its
 * own rate card; a level without one inherits from the level above. The first click on a row
 * selects it (and highlights it on the map); clicking the selected row, Enter, or its arrow
 * opens the level below.
 */
export default function SetFairPriceZoneWiseFlow() {
  const [level, setLevel] = useState<PricingLevel>('country')
  const [countries, setCountries] = useState<PricingCountry[] | null>(null)
  const [states, setStates] = useState<PricingState[] | null>(null)
  const [cities, setCities] = useState<PricingCity[] | null>(null)
  const [zones, setZones] = useState<PricingZone[] | null>(null)
  const [country, setCountry] = useState<PricingCountry | null>(null)
  const [state, setState] = useState<PricingState | null>(null)
  const [city, setCity] = useState<PricingCity | null>(null)
  const [picked, setPicked] = useState<Set<string>>(new Set())
  const [query, setQuery] = useState('')
  const [listError, setListError] = useState<string | null>(null)
  const [places, setPlaces] = useState<Record<string, PricingPlace>>({})
  const [rule, setRule] = useState<PricingRule | null>(null)
  const [ruleError, setRuleError] = useState<string | null>(null)
  const [mapStatus, setMapStatus] = useState<{ status: MapStatus; message?: string }>({ status: 'loading' })
  const listRef = useRef<HTMLDivElement | null>(null)

  const fail = (e: unknown) => setListError(formatError(e))

  useEffect(() => {
    novaAdminApi
      .pricingCountries()
      .then((list) => {
        setCountries(list)
        setCountry(list.find((c) => c.iso === DEFAULT_COUNTRY) ?? list[0] ?? null)
      })
      .catch(fail)
  }, [])

  /** Looks up (once) a place's Google boundary id and bounds. */
  const requested = useRef(new Set<string>())
  const place = useCallback(async (lvl: Exclude<PricingLevel, 'zone'>, id: string) => {
    const key = `${lvl}:${id}`
    if (requested.current.has(key)) return
    requested.current.add(key)
    try {
      const p = await novaAdminApi.pricingPlace(lvl, id)
      setPlaces((m) => ({ ...m, [key]: p }))
    } catch (e) {
      requested.current.delete(key)
      toast.error(formatError(e))
    }
  }, [])

  useEffect(() => {
    if (country) void place('country', country.iso)
  }, [country, place])
  useEffect(() => {
    if (state) void place('state', state.id)
  }, [state, place])
  useEffect(() => {
    if (city) void place('city', String(city.id))
  }, [city, place])

  const scope: PricingScope | null = useMemo(() => {
    if (!country) return null
    if (level === 'country') return { country: country.iso }
    if (level === 'state') return state ? { country: country.iso, state: state.id } : null
    if (level === 'city') return state && city ? { country: country.iso, state: state.id, city: city.id } : null
    const first = zones?.find((z) => picked.has(z.h3_index))
    return state && city && first ? { country: country.iso, state: state.id, city: city.id, zone: first.h3_index } : null
  }, [level, country, state, city, zones, picked])

  const scopeKey = JSON.stringify(scope) + (level === 'zone' ? [...picked].sort().join() : '')
  useEffect(() => {
    setRule(null)
    setRuleError(null)
    if (!scope) return
    let live = true
    novaAdminApi
      .pricingRule(scope)
      .then((r) => live && setRule(r))
      .catch((e) => live && setRuleError(formatError(e)))
    return () => {
      live = false
    }
  }, [JSON.stringify(scope)]) // eslint-disable-line react-hooks/exhaustive-deps

  // ---- navigation ----
  const open = async (target: PricingLevel) => {
    setQuery('')
    setListError(null)
    setLevel(target)
    try {
      if (target === 'state' && country) {
        setStates(null)
        const list = await novaAdminApi.pricingStates(country.iso)
        setStates(list)
        // Start on the state most riders are in.
        setState((s) => (s && list.some((x) => x.id === s.id) ? s : ([...list].sort((a, b) => b.population - a.population)[0] ?? null)))
      } else if (target === 'city' && state) {
        setCities(null)
        const list = await novaAdminApi.pricingCities(state.id)
        setCities(list)
        setCity((c) => (c && list.some((x) => x.id === c.id) ? c : (list[0] ?? null)))
      } else if (target === 'zone' && city) {
        setZones(null)
        const list = await novaAdminApi.pricingZones(city.id)
        setZones(list)
        setPicked(new Set(list[0] ? [list[0].h3_index] : []))
      }
    } catch (e) {
      fail(e)
    }
  }

  const drill = () => {
    if (level === 'country' && country) void open('state')
    else if (level === 'state' && state) void open('city')
    else if (level === 'city' && city) void open('zone')
  }
  const goTo = (target: PricingLevel) => {
    setQuery('')
    setListError(null)
    setLevel(target)
  }
  const up = () => goTo(level === 'zone' ? 'city' : level === 'city' ? 'state' : 'country')

  const pickCountry = (c: PricingCountry) => {
    if (c.iso !== country?.iso) {
      setState(null)
      setCity(null)
      setStates(null)
      setCities(null)
    }
    setCountry(c)
  }
  const pickState = (s: PricingState) => {
    if (s.id !== state?.id) {
      setCity(null)
      setCities(null)
    }
    setState(s)
  }
  const pickZone = (z: PricingZone, additive: boolean) =>
    setPicked((cur) => {
      if (!additive) return new Set([z.h3_index])
      const next = new Set(cur)
      if (next.has(z.h3_index) && next.size > 1) next.delete(z.h3_index)
      else next.add(z.h3_index)
      return next
    })

  // ---- rows for the current level ----
  const rows: Row[] | null = useMemo(() => {
    const q = query.trim().toLowerCase()
    const match = (name: string) => !q || name.toLowerCase().includes(q)
    if (level === 'country')
      return (
        countries
          ?.filter((c) => match(c.name) || c.iso.toLowerCase() === q)
          .map((c) => ({ key: c.iso, name: c.name, meta: [c.iso, c.currency].filter(Boolean).join(' · '), hasRule: c.has_rule, rulesBelow: c.rules_below })) ?? null
      )
    if (level === 'state')
      return (
        states
          ?.filter((s) => match(s.name))
          .map((s) => ({ key: s.id, name: s.name, meta: `${count(s.city_count)} ${s.city_count === 1 ? 'city' : 'cities'}`, hasRule: s.has_rule, rulesBelow: s.rules_below })) ?? null
      )
    if (level === 'city')
      return (
        cities
          ?.filter((c) => match(c.name))
          .map((c) => ({ key: String(c.id), name: c.name, meta: `${count(c.population)} people`, hasRule: c.has_rule, rulesBelow: c.rules_below })) ?? null
      )
    return (
      zones
        ?.map((z, i) => ({ key: z.h3_index, name: `Zone ${i + 1}`, meta: z.h3_index, hasRule: z.has_rule, rulesBelow: 0 }))
        .filter((r) => match(r.name) || r.meta.includes(q)) ?? null
    )
  }, [level, query, countries, states, cities, zones])

  const selectedKey = level === 'country' ? country?.iso : level === 'state' ? state?.id : level === 'city' && city ? String(city.id) : undefined
  const isSelected = (key: string) => (level === 'zone' ? picked.has(key) : key === selectedKey)

  const choose = (key: string, additive = false) => {
    if (level === 'zone') {
      const z = zones?.find((x) => x.h3_index === key)
      if (z) pickZone(z, additive)
      return
    }
    if (key === selectedKey) return drill()
    if (level === 'country') {
      const c = countries?.find((x) => x.iso === key)
      if (c) pickCountry(c)
    } else if (level === 'state') {
      const s = states?.find((x) => x.id === key)
      if (s) pickState(s)
    } else {
      const c = cities?.find((x) => String(x.id) === key)
      if (c) setCity(c)
    }
  }

  // Keyboard: arrows move the selection (and the map), Enter opens, Backspace goes up.
  const onListKey = (e: React.KeyboardEvent) => {
    if (e.key === 'Backspace' && !query && level !== 'country') {
      e.preventDefault()
      return up()
    }
    if (!rows?.length) return
    const at = rows.findIndex((r) => isSelected(r.key))
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault()
      const next = rows[Math.min(rows.length - 1, Math.max(0, at + (e.key === 'ArrowDown' ? 1 : -1)))]
      if (next && (level === 'zone' || next.key !== selectedKey)) choose(next.key)
    } else if (e.key === 'Enter' && level !== 'zone') {
      e.preventDefault()
      if (at < 0 && rows[0]) choose(rows[0].key)
      else drill()
    }
  }

  // Keep the selected row in view when it changes from the keyboard or the map.
  useEffect(() => {
    listRef.current?.querySelector('[aria-selected="true"]')?.scrollIntoView({ block: 'nearest' })
  }, [selectedKey, picked, level, rows?.length])

  // ---- map focus ----
  const countryPlace = country ? places[`country:${country.iso}`] : undefined
  const statePlace = state ? places[`state:${state.id}`] : undefined
  const cityPlace = city ? places[`city:${city.id}`] : undefined
  const focus = (level === 'country' ? countryPlace : level === 'state' ? statePlace : cityPlace) ?? null
  const context = (level === 'country' ? undefined : level === 'state' ? countryPlace : statePlace) ?? null

  const pickedZones = zones?.filter((z) => picked.has(z.h3_index)) ?? []
  const zoneNo = (zones?.findIndex((z) => picked.has(z.h3_index)) ?? 0) + 1
  const target =
    level === 'country'
      ? country?.name
      : level === 'state'
        ? state?.name
        : level === 'city'
          ? city?.name
          : pickedZones.length > 1
            ? `${pickedZones.length} zones in ${city?.name}`
            : `Zone ${zoneNo}, ${city?.name}`
  const parentName = level === 'state' ? country?.name : level === 'city' ? state?.name : level === 'zone' ? city?.name : null

  const markRule = (has: boolean) => {
    const patch = <T,>(list: T[] | null, is: (x: T) => boolean, f: (x: T) => T) => list?.map((x) => (is(x) ? f(x) : x)) ?? null
    if (level === 'country') setCountries((l) => patch(l, (c) => c.iso === country?.iso, (c) => ({ ...c, has_rule: has })))
    if (level === 'state') setStates((l) => patch(l, (s) => s.id === state?.id, (s) => ({ ...s, has_rule: has })))
    if (level === 'city') setCities((l) => patch(l, (c) => c.id === city?.id, (c) => ({ ...c, has_rule: has })))
    if (level === 'zone') setZones((l) => patch(l, (z) => picked.has(z.h3_index), (z) => ({ ...z, has_rule: has })))
  }

  const save = async (rules: PricingRule['rules'], rates: PricingRule['rates'], reason: string) => {
    if (!scope) return
    const r = await novaAdminApi.savePricingRule({ ...scope, zones: level === 'zone' ? [...picked] : undefined, rules, rates, reason })
    setRule(r)
    markRule(true)
    toast.success(`Prices saved for ${target}`)
  }
  const reset = async (reason: string) => {
    if (!scope) return
    const r = await novaAdminApi.resetPricingRule({ ...scope, zones: level === 'zone' ? [...picked] : undefined, reason })
    setRule(r)
    markRule(false)
    if (r.source.level !== 'none' && r.source.name) {
      toast.success(`${target} now uses ${r.source.name}’s prices`)
    } else {
      toast.success(`Bookings paused in ${target}`)
    }
  }

  const crumbs: { label: string; level: PricingLevel }[] = [{ label: 'Countries', level: 'country' }]
  if (level !== 'country' && country) crumbs.push({ label: country.name, level: 'state' })
  if ((level === 'city' || level === 'zone') && state) crumbs.push({ label: state.name, level: 'city' })
  if (level === 'zone' && city) crumbs.push({ label: city.name, level: 'zone' })

  const listTitle =
    level === 'country' ? 'Countries' : level === 'state' ? `States in ${country?.name}` : level === 'city' ? `Cities in ${state?.name}` : `Zones in ${city?.name}`

  return (
    <div className="flex flex-col gap-4 xl:h-[calc(100svh-7rem)] xl:min-h-[640px]">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div className="space-y-1">
          <h1 className="text-xl font-medium tracking-tight">Set prices</h1>
          <p className="text-sm text-muted-foreground">Prices apply where riders are picked up. A place without its own prices uses the place it’s in.</p>
        </div>
        <Breadcrumb>
          <BreadcrumbList>
            {crumbs.map((c, i) => (
              <span key={c.level} className="contents">
                {i > 0 && <BreadcrumbSeparator />}
                <BreadcrumbItem>
                  {i === crumbs.length - 1 ? (
                    <BreadcrumbPage>{c.label}</BreadcrumbPage>
                  ) : (
                    <BreadcrumbLink asChild>
                      <button type="button" onClick={() => goTo(c.level)}>
                        {c.label}
                      </button>
                    </BreadcrumbLink>
                  )}
                </BreadcrumbItem>
              </span>
            ))}
          </BreadcrumbList>
        </Breadcrumb>
      </div>

      <div className="grid min-h-0 flex-1 grid-cols-1 gap-4 lg:grid-cols-[300px_minmax(0,1fr)] xl:grid-cols-[264px_minmax(0,1fr)_380px] 2xl:grid-cols-[300px_minmax(0,1fr)_420px]">
        {/* Place list */}
        <Card className="flex h-[480px] flex-col gap-0 overflow-hidden py-0 lg:h-[600px] xl:h-auto xl:min-h-0">
          <div className="space-y-3 border-b p-3">
            <div className="flex items-center justify-between gap-2">
              <h2 className="truncate text-sm font-medium">{listTitle}</h2>
              {rows && <span className="text-xs text-muted-foreground tabular-nums">{count(rows.length)}</span>}
            </div>
            <div className="relative">
              <Search className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" aria-hidden />
              <Input
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                onKeyDown={onListKey}
                placeholder="Search"
                aria-label={`Search ${listTitle.toLowerCase()}`}
                className="h-8 pl-8"
              />
            </div>
            {level === 'zone' && zones && (
              <div className="flex items-center justify-between text-xs text-muted-foreground">
                <span>Shift-click to select several</span>
                <span className="flex gap-1">
                  <Button variant="ghost" size="sm" className="h-6 px-2 text-xs" onClick={() => setPicked(new Set(zones.map((z) => z.h3_index)))}>
                    All
                  </Button>
                  <Button variant="ghost" size="sm" className="h-6 px-2 text-xs" onClick={() => setPicked(new Set(zones[0] ? [zones[0].h3_index] : []))}>
                    Clear
                  </Button>
                </span>
              </div>
            )}
          </div>
          <div
            ref={listRef}
            role="listbox"
            aria-label={listTitle}
            aria-multiselectable={level === 'zone'}
            tabIndex={0}
            onKeyDown={onListKey}
            className="min-h-0 flex-1 overflow-y-auto p-1.5 outline-none focus-visible:ring-2 focus-visible:ring-ring/50"
          >
            {listError ? (
              <p role="alert" className="p-3 text-sm text-destructive">
                {listError}
              </p>
            ) : !rows ? (
              Array.from({ length: 8 }, (_, i) => <Skeleton key={i} className="m-1.5 h-9" />)
            ) : rows.length === 0 ? (
              <p className="p-3 text-sm text-muted-foreground">{query ? `Nothing matches “${query}”` : 'No places here yet'}</p>
            ) : (
              rows.map((r) => {
                const on = isSelected(r.key)
                return (
                  <div
                    key={r.key}
                    role="option"
                    aria-selected={on}
                    onClick={(e) => choose(r.key, e.shiftKey || e.metaKey || e.ctrlKey)}
                    className={cn(
                      'relative flex h-11 cursor-pointer items-center gap-2 rounded-md px-2.5 text-sm select-none',
                      on ? 'bg-accent text-accent-foreground before:absolute before:inset-y-2 before:left-0 before:w-0.5 before:rounded-full before:bg-primary' : 'hover:bg-muted/60',
                    )}
                  >
                    <span
                      className={cn('size-1.5 shrink-0 rounded-full', r.hasRule ? 'bg-[#3f7d4e]' : 'bg-transparent')}
                      role={r.hasRule ? 'img' : undefined}
                      aria-label={r.hasRule ? 'Own prices' : undefined}
                    />
                    <span className="min-w-0 flex-1">
                      <span className={cn('block truncate', on && 'font-medium text-foreground')}>{r.name}</span>
                      <span className="block truncate text-xs text-muted-foreground">
                        {r.meta}
                        {r.rulesBelow > 0 && ` · ${r.rulesBelow} priced inside`}
                      </span>
                    </span>
                    {level !== 'zone' && on && (
                      <Button
                        variant="ghost"
                        size="sm"
                        className="h-7 gap-0.5 px-2 text-xs"
                        onClick={(e) => {
                          e.stopPropagation()
                          drill()
                        }}
                        aria-label={`Open ${CHILD[level].toLowerCase()} in ${r.name}`}
                      >
                        {CHILD[level]}
                        <ChevronRight className="size-3.5" aria-hidden />
                      </Button>
                    )}
                  </div>
                )
              })
            )}
          </div>
          <p className="border-t px-3 py-2 text-[11px] text-muted-foreground">
            Places from{' '}
            <a href="https://www.geonames.org" target="_blank" rel="noreferrer" className="underline underline-offset-2">
              GeoNames
            </a>
            , CC BY 4.0
          </p>
        </Card>

        {/* Map */}
        <Card className="relative h-[420px] gap-0 overflow-hidden py-0 lg:h-[600px] xl:h-auto xl:min-h-0">
          <PricingMap
            focus={focus}
            context={context}
            zones={level === 'zone' ? (zones ?? []) : []}
            selectedZones={picked}
            onZoneClick={pickZone}
            onStatus={(status, message) => setMapStatus({ status, message })}
          />
          {mapStatus.status === 'error' && (
            <div className="absolute inset-0 flex items-center justify-center bg-muted/60 p-6 text-center text-sm">
              <span role="alert">{mapStatus.message}</span>
            </div>
          )}
          <div className="absolute bottom-3 left-3 flex items-center gap-3 rounded-md bg-background/95 px-2.5 py-1.5 text-xs shadow-sm">
            <span className="flex items-center gap-1.5">
              <span className="size-2.5 rounded-sm bg-[#c96442]" aria-hidden />
              Selected
            </span>
            <span className="flex items-center gap-1.5">
              <span className="size-2.5 rounded-sm bg-[#3f7d4e]" aria-hidden />
              Own prices
            </span>
          </div>
        </Card>

        {/* Prices */}
        <Card className="min-h-[560px] gap-0 overflow-hidden py-0 lg:col-span-2 xl:col-span-1 xl:min-h-0">
          {rule && target ? (
            <RateCardEditor
              key={scopeKey}
              rule={rule}
              target={target}
              parentName={parentName ?? null}
              zoneCount={level === 'zone' ? pickedZones.length : 1}
              onSave={save}
              onReset={reset}
            />
          ) : ruleError ? (
            <p role="alert" className="p-5 text-sm text-destructive">
              {ruleError}
            </p>
          ) : !scope ? (
            <div className="flex h-full flex-col items-center justify-center gap-2 p-8 text-center text-sm text-muted-foreground">
              <MapPinned className="size-5" aria-hidden />
              Pick a place to see its prices
            </div>
          ) : (
            <div className="space-y-3 p-5">
              <Skeleton className="h-5 w-40" />
              <Skeleton className="h-4 w-full" />
              <Skeleton className="h-32 w-full" />
              <Skeleton className="h-64 w-full" />
            </div>
          )}
        </Card>
      </div>
    </div>
  )
}
