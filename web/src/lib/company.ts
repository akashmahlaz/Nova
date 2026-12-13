/**
 * Company details for the public legal and support pages.
 *
 * Source: New Zealand Companies Office certificate of incorporation for
 * NOVA TAXIS LIMITED, generated 29 June 2026.
 * Company 9399303 · NZBN 9429053389596.
 *
 * These values appear on Play Store–facing pages, so change them here once and
 * every page follows.
 */
export const COMPANY = {
  name: 'Nova Taxis Limited',
  legalName: 'NOVA TAXIS LIMITED',
  tradingName: 'Nova Taxis',
  companyNumber: '9399303',
  nzbn: '9429053389596',
  incorporated: '3 February 2026',
  dunsNumber: '594335430',
  address: {
    street: '209A Pomona Street',
    suburb: 'Strathern',
    city: 'Invercargill',
    postcode: '9812',
    country: 'New Zealand',
  },
  email: 'info@novataxis.co.nz',
  phone: '0800 11 9090',
  phoneHref: '+64800119090',
  website: 'https://www.novataxis.co.nz',
} as const

/** `209A Pomona Street, Strathern, Invercargill 9812, New Zealand` */
export const COMPANY_ADDRESS_LINE = [
  COMPANY.address.street,
  COMPANY.address.suburb,
  `${COMPANY.address.city} ${COMPANY.address.postcode}`,
  COMPANY.address.country,
].join(', ')

/** Effective date shown on the policy pages. Matches the last content review. */
export const POLICY_UPDATED = '13 December 2026'

/** Public pages linked from both apps and the Play Store listing. */
export const LEGAL_LINKS = [
  { to: '/support', label: 'Support' },
  { to: '/privacy', label: 'Privacy' },
  { to: '/terms', label: 'Terms' },
  { to: '/delete-account', label: 'Delete account' },
] as const

/** Play Store package ids, used where a policy needs to name the apps. */
export const APPS = [
  { name: 'Nova', packageId: 'com.nova.kiwiriders', role: 'riders' },
  { name: 'Nova Driver', packageId: 'com.nova.driver', role: 'drivers' },
] as const
