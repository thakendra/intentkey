/**
 * Cultural Register Dial instructions. Ids match ai.intentkey.core.register.CulturalRegisters on the
 * client; an unknown id is rejected rather than ignored.
 */
export const REGISTERS: Record<string, { language: string; instruction: string }> = {
  'en.casual': { language: 'en', instruction: 'Relaxed, friendly English; contractions are welcome.' },
  'en.business': { language: 'en', instruction: 'Polite, professional English without stiffness or jargon.' },
  'en.uk': { language: 'en', instruction: 'British conventions: understated, indirect, softened requests ("would you mind…", "it might be worth…").' },
  'en.us_direct': { language: 'en', instruction: 'US business directness: put the request or conclusion first, keep courtesy brief.' },
  'es.tu': { language: 'es', instruction: 'Use informal "tú" forms consistently.' },
  'es.usted': { language: 'es', instruction: 'Use formal "usted" forms consistently, with courteous phrasing appropriate for clients, elders or officials.' },
  'es.latam_warm': { language: 'es', instruction: 'Latin American conventions: warm greetings and closings, softened requests, Latin American vocabulary.' },
  'es.peninsular': { language: 'es', instruction: 'Spain (peninsular) vocabulary and conventions; courteous but direct.' },
  'fr.tu': { language: 'fr', instruction: 'Use informal "tu" forms consistently.' },
  'fr.vous': { language: 'fr', instruction: 'Use polite "vous" forms consistently.' },
  'fr.vous_soutenu': { language: 'fr', instruction: 'Formal French correspondence: "vous", formal openings and closing formulas.' },
  'de.du': { language: 'de', instruction: 'Use informal "du" forms consistently.' },
  'de.sie': { language: 'de', instruction: 'Use polite "Sie" forms consistently.' },
  'de.sie_business': { language: 'de', instruction: 'Formal German business correspondence: "Sie", formal greeting and closing.' },
  'ne.hajur': { language: 'ne', instruction: 'Nepali with "hajur" and the most respectful (high honorific) verb forms, as for elders, officials or customers owed deference.' },
  'ne.tapai': { language: 'ne', instruction: 'Nepali with polite "tapai" and matching verb forms (garnuhos, hunuhuncha), as for colleagues and people one respects.' },
  'ne.timi': { language: 'ne', instruction: 'Casual Nepali with "timi" and familiar verb forms, as between friends of similar age.' },
  'hi.aap': { language: 'hi', instruction: 'Hindi with polite "aap" and respectful verb forms (kijiye, hain).' },
  'hi.tum': { language: 'hi', instruction: 'Casual Hindi with "tum" and familiar verb forms, as between friends.' },
  'bn.apni': { language: 'bn', instruction: 'Polite Bengali with "apni" and respectful verb forms (korun, bolun).' },
  'bn.tumi': { language: 'bn', instruction: 'Familiar Bengali with "tumi" and its verb forms, as between friends and family.' },
  'ur.aap': { language: 'ur', instruction: 'Polite Urdu with "aap" and respectful verb forms (kijiye, farmaiye).' },
  'ur.tum': { language: 'ur', instruction: 'Familiar Urdu with "tum" and its verb forms, as between friends and family.' },
  'ja.plain': { language: 'ja', instruction: 'Japanese plain form (casual, between close peers).' },
  'ja.teineigo': { language: 'ja', instruction: 'Japanese teineigo (desu/masu polite form).' },
  'ja.keigo': { language: 'ja', instruction: 'Japanese keigo with appropriate honorific (sonkeigo) and humble (kenjōgo) forms.' },
};
