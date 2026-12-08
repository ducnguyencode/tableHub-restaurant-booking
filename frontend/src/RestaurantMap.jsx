import { useEffect, useRef } from 'react';
import { Link } from 'react-router-dom';
import L from 'leaflet';
import 'leaflet/dist/leaflet.css';

export default function RestaurantMap({ restaurants, center, onPick }) {
  const element = useRef();
  const map = useRef();
  const layer = useRef();
  const [latitude, longitude] = center || [];

  useEffect(() => {
    const instance = L.map(element.current).setView([16, 108], 5);
    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 19,
      attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>',
    }).addTo(instance);
    layer.current = L.layerGroup().addTo(instance);
    map.current = instance;
    return () => instance.remove();
  }, []);

  useEffect(() => {
    const instance = map.current;
    layer.current.clearLayers();
    const positions = [];
    for (const restaurant of restaurants) {
      if (restaurant.latitude == null || restaurant.longitude == null) continue;
      const point = [restaurant.latitude, restaurant.longitude];
      positions.push(point);
      const popup = document.createElement(onPick ? 'span' : 'a');
      popup.textContent = restaurant.name;
      if (!onPick) popup.href = '/restaurants/' + encodeURIComponent(restaurant.slug);
      L.circleMarker(point, { radius: 8, color: '#812c1b', fillColor: '#ad4329', fillOpacity: 0.85 })
        .addTo(layer.current).bindPopup(popup);
    }
    if (latitude != null && longitude != null) {
      const point = [latitude, longitude];
      positions.push(point);
      L.circleMarker(point, { radius: 6, color: '#234d69', fillOpacity: 0.8 }).addTo(layer.current);
    }
    if (positions.length) instance.fitBounds(positions, { padding: [30, 30], maxZoom: 15 });
    else instance.setView([16, 108], 5);
  }, [restaurants, latitude, longitude, onPick]);

  useEffect(() => {
    if (!onPick) return;
    const pick = (event) => onPick(event.latlng.lat.toFixed(8), event.latlng.wrap().lng.toFixed(8));
    const instance = map.current;
    instance.on('click', pick);
    return () => instance.off('click', pick);
  }, [onPick]);

  return <div ref={element} className="map" aria-label="Restaurant map" />;
}
