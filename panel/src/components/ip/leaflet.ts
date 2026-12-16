/*
 * Leaflet and its styles, loaded with the map window only (a chunk of its
 * own, not in the first download of the panel).
 */
import 'leaflet/dist/leaflet.css'

export { circleMarker, map, tileLayer } from 'leaflet'
export type { Map, TileLayerOptions } from 'leaflet'
