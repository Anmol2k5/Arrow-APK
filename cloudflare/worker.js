import release from './release.json' with { type: 'json' };
import { respond } from './response.js';

export default {
  fetch(request) {
    return respond(request, release);
  },
};
