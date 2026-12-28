const session = awaitSession();
const byId = id => document.getElementById(id);
const money = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR' });
const indiaToday = () => {
  const parts = new Intl.DateTimeFormat('en', {
    timeZone: 'Asia/Kolkata', year: 'numeric', month: '2-digit', day: '2-digit'
  }).formatToParts();
  return ['year', 'month', 'day'].map(type => parts.find(part => part.type === type).value).join('-');
};

async function awaitSession() {
  const response = await fetch('/api/session');
  if (!response.ok) throw new Error('Could not load your account session.');
  return response.json();
}

function notice(message) {
  byId('status').textContent = message;
  if (message) byId('status').scrollIntoView({ block: 'nearest' });
}

async function api(path, data) {
  const options = data === undefined ? {} : {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-CSRF-TOKEN': (await session).csrf },
    body: JSON.stringify(data)
  };
  const response = await fetch('/api' + path, options);
  if (!response.ok) {
    const body = await response.json().catch(() => ({}));
    throw new Error(body.detail || ({
      400: 'Check the values you entered.',
      401: 'Sign in to continue.',
      403: 'Your account cannot perform this action.',
      404: 'The requested item could not be found.',
      409: 'The request conflicts with an existing booking or account.'
    })[response.status] || 'The request could not be completed.');
  }
  return response.headers.get('content-type')?.includes('json') ? response.json() : undefined;
}

function element(tag, text) {
  const node = document.createElement(tag);
  if (text !== undefined) node.textContent = text;
  return node;
}

function button(label, action) {
  const node = element('button', label);
  node.addEventListener('click', async () => {
    node.disabled = true;
    try { await action(); } catch (error) { notice(error.message); }
    finally { node.disabled = false; }
  });
  return node;
}

function bindForm(id, action) {
  byId(id).addEventListener('submit', async event => {
    event.preventDefault();
    const form = event.currentTarget;
    const submit = form.querySelector('button');
    submit.disabled = true;
    try { await action(Object.fromEntries(new FormData(form)), form); }
    catch (error) { notice(error.message); }
    finally { submit.disabled = false; }
  });
}

async function search(values) {
  const query = new URLSearchParams(values);
  const hotels = await api('/hotels?' + query);
  const results = byId('results');
  byId('hotel-details').hidden = true;
  results.hidden = false;
  results.replaceChildren(element('h2', 'Hotels in ' + values.city));
  if (hotels.length === 0) results.append(element('p', 'No hotels are listed in this city yet.'));
  for (const hotel of hotels) {
    const card = element('article');
    if (hotel.photo_url) {
      const image = element('img');
      image.src = hotel.photo_url;
      image.alt = hotel.name;
      image.loading = 'lazy';
      image.referrerPolicy = 'no-referrer';
      image.addEventListener('error', () => image.remove());
      card.append(image);
    }
    const price = hotel.from_rate == null ? 'No rooms available for these dates and guest count.'
      : 'From ' + money.format(hotel.from_rate) + ' per night';
    const detailsButton = button('View hotel details', async () => {
      const [rooms, account] = await Promise.all([api('/hotels/' + hotel.id + '/rooms?' + query), session]);
      if (!results.contains(card) || results.hidden) return;
      showHotelDetails(hotel, card.querySelector('img'), rooms, account, values, detailsButton);
    });
    card.append(element('h3', hotel.name), element('p', hotel.address), element('p', price), detailsButton);
    results.append(card);
  }
}

function showHotelDetails(hotel, cover, rooms, account, values, detailsButton) {
  const details = byId('hotel-details');
  const results = byId('results');
  const back = button('Back to search results', () => {
    details.hidden = true;
    results.hidden = false;
    detailsButton.focus();
  });
  const overview = element('div');
  overview.className = 'hotel-overview';
  const about = element('div');
  const heading = element('h2', hotel.name);
  heading.tabIndex = -1;
  about.append(heading, element('p', hotel.address + ' · ' + hotel.city),
    element('h3', 'About the hotel'), element('p', hotel.description));
  overview.append(about);
  if (cover) {
    const photo = cover.cloneNode();
    photo.addEventListener('error', () => photo.remove());
    overview.append(photo);
  }

  const roomList = element('div');
  roomList.className = 'hotel-rooms';
  for (const room of rooms) {
    const row = element('article');
    row.append(element('h4', room.name),
      element('p', 'Sleeps ' + room.capacity + ' · ' + money.format(room.nightly_rate) + ' per night'),
      element('p', money.format(room.total) + ' total · Pay at the hotel'));
    if (account.role === 'GUEST') {
      row.append(button('Book room', async () => {
        await api('/bookings', {
          roomId: room.id, checkIn: values.checkIn, checkOut: values.checkOut, guests: Number(values.guests)
        });
        notice('Room booked. Your confirmation number is in My Bookings.');
        await Promise.all([search(values), loadBookings(false)]);
      }));
    }
    roomList.append(row);
  }
  if (!rooms.length) roomList.append(element('p', 'No rooms available. Try different dates or a different guest count.'));
  details.replaceChildren(back, overview, element('h3', 'Available rooms'),
    element('p', values.checkIn + ' to ' + values.checkOut + ' · Guests: ' + values.guests), roomList);
  results.hidden = true;
  details.hidden = false;
  heading.focus();
}

async function loadBookings(business) {
  const list = byId(business ? 'business-bookings' : 'personal-bookings');
  const bookings = await api(business ? '/business/bookings' : '/bookings');
  list.replaceChildren();
  if (bookings.length === 0) list.append(element('p', 'No bookings yet.'));
  for (const booking of bookings) {
    const row = element('article');
    row.append(element('strong', '#' + booking.id + ' · ' + booking.hotel + ' · ' + booking.room),
      element('p', booking.check_in + ' to ' + booking.check_out + ' · Guests: ' + booking.guests + ' · ' +
        money.format(booking.total) + ' · ' + (booking.cancelled ? 'Cancelled' : 'Confirmed')));
    if (business) row.append(element('p', booking.guest));
    if (!business && !booking.cancelled && booking.check_in > indiaToday()) {
      row.append(button('Cancel booking', async () => {
        if (!window.confirm('Cancel this reservation?')) return;
        await api('/bookings/' + booking.id + '/cancel', {});
        await loadBookings(false);
        notice('Booking cancelled.');
      }));
    }
    list.append(row);
  }
}

async function loadOwnedHotels() {
  const hotels = await api('/business/hotels');
  byId('owned-hotels').replaceChildren(...hotels.map(hotel => new Option(hotel.name + ' — ' + hotel.city, hotel.id)));
  byId('create-room').hidden = hotels.length === 0;
}

async function initialize() {
  const account = await session;
  for (const field of document.querySelectorAll('input[name="_csrf"]')) field.value = account.csrf;
  for (const field of document.querySelectorAll('input[type="date"]')) field.min = indiaToday();
  byId('logout').hidden = !account.email;
  byId('signed-in').textContent = (account.fullName || account.email) +
    (account.role === 'BUSINESS' ? ' · Business account' : ' · Personal account');
  byId('personal').hidden = account.role !== 'GUEST';
  byId('business').hidden = account.role !== 'BUSINESS';
  if (account.role === 'GUEST') await loadBookings(false);
  if (account.role === 'BUSINESS') await Promise.all([loadOwnedHotels(), loadBookings(true)]);
}

bindForm('search-form', async values => { await search(values); notice(''); });
bindForm('create-hotel', async (values, form) => {
  await api('/business/hotels', values);
  form.reset();
  await loadOwnedHotels();
  notice('Hotel added. Add a room to make it bookable.');
});
bindForm('create-room', async ({ hotelId, name, capacity, rate }, form) => {
  await api('/business/hotels/' + hotelId + '/rooms', { name, capacity: Number(capacity), rate });
  form.reset();
  notice('Room added.');
});
initialize().catch(error => notice(error.message));
