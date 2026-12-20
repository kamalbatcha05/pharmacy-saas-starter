import type { Shop } from '../types';
import type { SubscriptionForm } from '../types';

export function today() {
  return new Date().toISOString().slice(0, 10);
}

export function nextYear() {
  const date = new Date();
  date.setFullYear(date.getFullYear() + 1);
  return date.toISOString().slice(0, 10);
}

export function subscriptionForm(shop: Shop): SubscriptionForm {
  return {
    planName: shop.planName || 'Standard',
    startsOn: shop.startsOn || today(),
    expiresOn: shop.expiresOn || nextYear(),
    locked: shop.subscriptionStatus === 'LOCKED',
  };
}
