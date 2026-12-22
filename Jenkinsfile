// Jenkins pipeline: build + test, then (on the main branch) deploy with docker compose on THIS machine.
// Use it when Jenkins runs on the same Linux server as the app (see DEPLOY.md, "Jenkins").
//
// One-time Jenkins setup:
//   1. Manage Jenkins > Credentials > add a "Secret file" with id  dm-env  = your filled-in .env
//   2. The jenkins user must be able to run docker:  sudo usermod -aG docker jenkins  (then restart Jenkins)
//   3. New Item > Pipeline > "Pipeline script from SCM" > your GitHub repo URL, branch */main
//   4. Trigger: GitHub webhook (push) or "Poll SCM" with  H/2 * * * *
pipeline {
  agent any
  options {
    timestamps()
    timeout(time: 45, unit: 'MINUTES')
    disableConcurrentBuilds()
    buildDiscarder(logRotator(numToKeepStr: '15'))
  }
  environment {
    COMPOSE = 'docker compose -f docker-compose.prod.yml -p delivery-mandate'
  }

  stages {
    stage('Backend tests') {
      agent { docker { image 'maven:3.9-eclipse-temurin-21'; args '-v $HOME/.m2:/root/.m2' } }
      steps { sh 'mvn -B -ntp verify' }
      post { always { junit allowEmptyResults: true, testResults: '**/target/surefire-reports/*.xml' } }
    }

    stage('Frontend build') {
      agent { docker { image 'node:22-alpine' } }
      steps { dir('frontend') { sh 'npm ci && npx ng build' } }
    }

    stage('Deploy') {
      when { branch 'main' }
      steps {
        withCredentials([file(credentialsId: 'dm-env', variable: 'DM_ENV')]) {
          sh '''
            cp "$DM_ENV" .env
            $COMPOSE up -d --build --remove-orphans
          '''
        }
      }
    }

    stage('Smoke test') {
      when { branch 'main' }
      steps {
        sh '''
          . ./.env
          for i in $(seq 1 60); do curl -sf -k "https://${SITE_ADDRESS}/" >/dev/null && break; sleep 5; done
          bash deploy/smoke.sh "https://${SITE_ADDRESS}"
        '''
      }
    }
  }

  post {
    always { sh 'rm -f .env' }
    failure { sh '$COMPOSE logs --no-color --tail=100 || true' }
    success { sh 'docker image prune -f || true' }
  }
}
