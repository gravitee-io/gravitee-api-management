const compression = require('compression');
const express = require('express');
const { createProxyMiddleware } = require('http-proxy-middleware');

const app = express();
const root = 'dist/classic';

app.use(compression());
app.use(express.static(root));
app.use(createProxyMiddleware({ pathFilter: '/portal', target: 'http://localhost:8083', changeOrigin: true }));

app.get('/{*path}', function (req, res) {
  res.sendFile('index.html', { root });
});

app.listen(4100, function () {
  console.log('Example app listening at http://localhost:4100');
});
