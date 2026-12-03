# Nginx

Here is a docker-compose to run APIM with nginx.

You can now access your component like this:

| Component      	| URL                      	 |
|----------------	|--------------------|
| Gateway        	| http://localhost/gateway/ 	 |
| Management API 	| http://localhost/management/ |
| Portal API 	    | http://localhost/portal/ |
| Console UI 	    | http://localhost/console/ |
| Portal UI 	    | http://localhost/  |
|                	| 	                  |

## How to run ?

⚠️ You need a license file to be able to run Enterprise Edition of APIM. Do not forget to add your license file into `./.license`.

⚠️ The Management API needs a unique JWT secret of at least 32 bytes. Create it once in this folder's `.env` file, which docker compose reads automatically: `echo "GRAVITEE_JWT_SECRET=$(openssl rand -base64 48)" >> .env`

`APIM_VERSION={APIM_VERSION} docker-compose up -d ` 

To be sure to fetch last version of images, you can do
`export APIM_VERSION={APIM_VERSION} && docker-compose down -v && docker-compose pull && docker-compose up`

