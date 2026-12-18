// Build sem CSS embutido (o CSP barraria o <style> injetado); o CSS entra pelo angular.json.
declare module 'sweetalert2/dist/sweetalert2.esm.js' {
  export * from 'sweetalert2';
  export { default } from 'sweetalert2';
}
