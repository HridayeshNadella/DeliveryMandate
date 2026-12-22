import { bootstrapApplication } from '@angular/platform-browser';
import { appConfig } from './app/app.config';
import { App } from './app/app';

// The kit's motion and layout scripts are plain modules that scan the DOM once, so they load after Angular has rendered.
bootstrapApplication(App, appConfig)
  .then(() => new Promise(r => setTimeout(r, 0)))
  .then(() => {
    if (['/admin', '/owner'].includes(location.pathname.replace(/\/+$/, '')) || location.pathname.startsWith('/s/')) { document.querySelector('body > nav.actionbar')?.remove(); return; } // the kit only drives the landing page
    for (const src of ['/assets/system.js', '/assets/motion/motion.js', '/assets/layout/layout.js', '/assets/diagrams/mount.js']) {
      const s = document.createElement('script');
      s.type = 'module'; s.src = src;
      document.body.append(s);
    }
  })
  .catch((err) => console.error(err));
